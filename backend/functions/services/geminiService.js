const { HttpsError } = require("firebase-functions/v2/https");

const DEFAULT_MODEL = process.env.GEMINI_MODEL || "gemini-3.5-flash-lite";
const DEFAULT_GEMINI_API_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
const REQUEST_TIMEOUT_MS = 45_000;

function getGeminiEndpoint(model) {
  const base = (process.env.GEMINI_API_BASE_URL || DEFAULT_GEMINI_API_BASE_URL).replace(/\/+$/, "");
  return `${base}/models/${encodeURIComponent(model)}:generateContent`;
}

function redactSecrets(text) {
  let out = String(text || "");
  out = out.replace(/("(?:apiKey|api_key|accessToken|access_token|refreshToken|refresh_token|idToken|id_token|clientSecret|authorization)"\s*:\s*")([^"]*)(")/gi, "$1[REDACTED]$3");
  out = out.replace(/\b(authorization|x-goog-api-key|x-api-key|x-firebase-appcheck)\s*[:=]\s*(?:Bearer\s+)?[^\s,;\"']+/gi, "$1: [REDACTED]");
  out = out.replace(/\bBearer\s+[A-Za-z0-9._\-~+/=]{6,}/gi, "Bearer [REDACTED]");
  out = out.replace(/([?&](?:key|api_key|token|access_token|refresh_token|secret)=)[^&\s"']+/gi, "$1[REDACTED]");
  out = out.replace(/\b(?:AQ\.[A-Za-z0-9._\-]{8,}|AIza[0-9A-Za-z_\-]{10,}|sk-(?:ant-|proj-|svcacct-)?[A-Za-z0-9_\-]{10,}|gsk_[A-Za-z0-9_\-]{10,}|[0-9a-fA-F]{32}\.[A-Za-z0-9_\-]{12,})\b/g, "[REDACTED_KEY]");
  return out;
}

function throwGeminiHttpError(status, errorText) {
  let detail = errorText;
  try {
    const parsed = JSON.parse(errorText);
    detail = parsed?.error?.message || errorText;
  } catch (_) {
    // Keep truncated raw text when body is not JSON
  }
  const safeDetail = redactSecrets(detail).slice(0, 300);

  if (status === 401) {
    throw new HttpsError("unauthenticated", `Gemini authentication failed (HTTP 401): ${safeDetail}`);
  }
  if (status === 403) {
    throw new HttpsError("permission-denied", `Gemini access denied (HTTP 403): ${safeDetail}`);
  }
  if (status === 429) {
    throw new HttpsError("resource-exhausted", `Gemini rate limit or quota exceeded (HTTP 429): ${safeDetail}`);
  }
  throw new HttpsError("internal", `Gemini API request failed (HTTP ${status}): ${safeDetail}`);
}

function shouldFallbackModel(status) {
  return status === 404 || status === 429 || status === 500 || status === 503;
}

async function callGeminiGenerateRaw({ apiKey, model, payload }) {
  const cleanKey = String(apiKey || "").trim();
  if (!cleanKey || cleanKey === "YOUR_GEMINI_API_KEY" || cleanKey === "YOUR_OPENAI_API_KEY") {
    throw new HttpsError(
      "failed-precondition",
      "GEMINI_API_KEY is not configured in Firebase Secret Manager or backend/functions/.secret.local."
    );
  }

  let response;
  try {
    response = await fetch(getGeminiEndpoint(model), {
      method: "POST",
      headers: {
        "x-goog-api-key": cleanKey,
        "Content-Type": "application/json"
      },
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS)
    });
  } catch (err) {
    if (err?.name === "TimeoutError" || err?.name === "AbortError") {
      throw new HttpsError("deadline-exceeded", "Timed out waiting for Gemini response.");
    }
    throw new HttpsError("unavailable", `Unable to reach Gemini service: ${redactSecrets(err?.message || "Network error")}`);
  }

  if (!response.ok) {
    const errorText = await response.text();
    return { ok: false, status: response.status, errorText };
  }

  try {
    const data = await response.json();
    return { ok: true, status: response.status, data };
  } catch (_) {
    throw new HttpsError("internal", "Gemini returned malformed JSON payload.");
  }
}

async function callGeminiWithFallback({ apiKey, model = DEFAULT_MODEL, payload }) {
  const first = await callGeminiGenerateRaw({ apiKey, model, payload });
  if (first.ok) return first.data;

  if (model !== DEFAULT_MODEL && shouldFallbackModel(first.status)) {
    const second = await callGeminiGenerateRaw({ apiKey, model: DEFAULT_MODEL, payload });
    if (second.ok) return second.data;
    throwGeminiHttpError(second.status, second.errorText);
  }
  throwGeminiHttpError(first.status, first.errorText);
}

function extractTextFromGeminiData(data) {
  const parts = data?.candidates?.[0]?.content?.parts;
  if (!Array.isArray(parts)) return "";
  return parts
    .filter((p) => !p?.thought && typeof p?.text === "string")
    .map((p) => p.text)
    .join("");
}

function extractSourcesFromGeminiData(data) {
  const chunks = data?.candidates?.[0]?.groundingMetadata?.groundingChunks;
  if (!Array.isArray(chunks)) return [];
  const seen = new Set();
  const out = [];
  for (const c of chunks) {
    const uri = typeof c?.web?.uri === "string" ? c.web.uri.trim() : "";
    if (!uri || seen.has(uri)) continue;
    seen.add(uri);
    const title = typeof c?.web?.title === "string" && c.web.title.trim() ? c.web.title.trim() : uri;
    out.push({ title, uri });
  }
  return out;
}

function parseLooseJson(rawText) {
  let cleaned = String(rawText || "").trim();
  if (cleaned.startsWith("```")) {
    cleaned = cleaned.replace(/^```(?:json)?/i, "").replace(/```$/, "").trim();
  }
  const start = cleaned.indexOf("{");
  const end = cleaned.lastIndexOf("}");
  if (start >= 0 && end > start) {
    cleaned = cleaned.slice(start, end + 1);
  }
  return JSON.parse(cleaned);
}

async function generateStructuredJson({
  apiKey,
  systemInstruction,
  prompt,
  temperature = 0.4,
  model = DEFAULT_MODEL
}) {
  const data = await callGeminiWithFallback({
    apiKey,
    model,
    payload: {
      systemInstruction: { parts: [{ text: systemInstruction }] },
      contents: [{ role: "user", parts: [{ text: prompt }] }],
      generationConfig: {
        temperature,
        responseMimeType: "application/json"
      }
    }
  });

  const text = extractTextFromGeminiData(data);
  if (!text.trim()) {
    throw new HttpsError("internal", "Gemini returned an empty structured response.");
  }
  try {
    return parseLooseJson(text);
  } catch (_) {
    throw new HttpsError("internal", "Gemini structured response was not valid JSON.");
  }
}

async function generateCoachReply({
  apiKey,
  systemInstruction,
  history,
  message,
  model = DEFAULT_MODEL,
  mode = "BALANCED",
  useGoogleSearch = false
}) {
  const temperature = mode === "FAST" ? 0.5 : 0.7;
  const rawHistory = (Array.isArray(history) ? history : [])
    .filter((m) => typeof m?.content === "string" && m.content.trim().length > 0);
  const firstUserIdx = rawHistory.findIndex((m) => m.sender === "USER");
  const normalizedHistory = firstUserIdx >= 0 ? rawHistory.slice(firstUserIdx) : [];

  const contents = [
    ...normalizedHistory.map((m) => ({
      role: m.sender === "USER" ? "user" : "model",
      parts: [{ text: m.content }]
    })),
    { role: "user", parts: [{ text: message }] }
  ];

  const basePayload = {
    systemInstruction: { parts: [{ text: systemInstruction }] },
    contents,
    generationConfig: { temperature }
  };

  let data;
  if (useGoogleSearch) {
    const withSearch = await callGeminiGenerateRaw({
      apiKey,
      model,
      payload: { ...basePayload, tools: [{ google_search: {} }] }
    });
    if (withSearch.ok) {
      data = withSearch.data;
    } else if ([400, 403, 429].includes(withSearch.status)) {
      data = await callGeminiWithFallback({ apiKey, model, payload: basePayload });
    } else if (model !== DEFAULT_MODEL && shouldFallbackModel(withSearch.status)) {
      data = await callGeminiWithFallback({ apiKey, model: DEFAULT_MODEL, payload: basePayload });
    } else {
      throwGeminiHttpError(withSearch.status, withSearch.errorText);
    }
  } else {
    data = await callGeminiWithFallback({ apiKey, model, payload: basePayload });
  }

  const reply = extractTextFromGeminiData(data);
  if (!reply.trim()) {
    throw new HttpsError("internal", "Gemini returned an empty reply.");
  }
  return {
    reply,
    sources: extractSourcesFromGeminiData(data)
  };
}

module.exports = {
  DEFAULT_MODEL,
  redactSecrets,
  parseLooseJson,
  generateStructuredJson,
  generateCoachReply,
  throwGeminiHttpError
};
