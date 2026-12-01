const { HttpsError } = require("firebase-functions/v2/https");
const { redactSecrets, parseLooseJson } = require("./geminiService");

const DEFAULT_ZAI_API_BASE_URL = "https://api.z.ai/api/paas/v4";
const DEFAULT_ZAI_MODEL = "glm-4.5";
const DEFAULT_ZAI_FAST_MODEL = "glm-4.5-air";
const REQUEST_TIMEOUT_MS = 50_000;

const ALLOWED_ZAI_MODELS = new Set([
  "glm-4.5",
  "glm-4.5-air",
  "glm-4.5-flash",
  "glm-4.6",
  "glm-4.7",
  "glm-4-plus",
  "glm-4-flash"
]);

const PLACEHOLDER_KEYS = new Set([
  "YOUR_ZAI_API_KEY",
  "YOUR_GEMINI_API_KEY",
  "YOUR_OPENAI_API_KEY"
]);

function getConfiguredDefaultModel() {
  const envModel = typeof process.env.ZAI_MODEL === "string" ? process.env.ZAI_MODEL.trim() : "";
  return envModel || DEFAULT_ZAI_MODEL;
}

function getConfiguredFastModel() {
  const envFast = typeof process.env.ZAI_FAST_MODEL === "string" ? process.env.ZAI_FAST_MODEL.trim() : "";
  return envFast || DEFAULT_ZAI_FAST_MODEL;
}

function getZaiBaseUrl(baseUrlOverride) {
  const raw = (typeof baseUrlOverride === "string" && baseUrlOverride.trim())
    ? baseUrlOverride.trim()
    : (process.env.ZAI_API_BASE_URL || DEFAULT_ZAI_API_BASE_URL);
  return raw.replace(/\/+$/, "");
}

function getZaiEndpoint(baseUrlOverride) {
  const base = getZaiBaseUrl(baseUrlOverride);
  if (base.endsWith("/chat/completions")) return base;
  return `${base}/chat/completions`;
}

function resolveZaiModel({ requestedModel, mode } = {}) {
  const defaultModel = getConfiguredDefaultModel();
  const fastModel = getConfiguredFastModel();
  const trimmed = typeof requestedModel === "string" ? requestedModel.trim() : "";
  if (trimmed && ALLOWED_ZAI_MODELS.has(trimmed)) {
    return trimmed;
  }
  if (mode === "FAST") {
    return fastModel;
  }
  return defaultModel;
}

function getFallbackModel(primaryModel) {
  const defaultModel = getConfiguredDefaultModel();
  const fastModel = getConfiguredFastModel();
  if (primaryModel !== fastModel) return fastModel;
  if (primaryModel !== defaultModel) return defaultModel;
  return null;
}

function supportsThinkingToggle(model, baseUrl) {
  const lowerModel = String(model || "").toLowerCase();
  const lowerUrl = String(baseUrl || "").toLowerCase();
  return lowerModel.startsWith("glm-4.5") ||
    lowerModel.startsWith("glm-4.6") ||
    lowerModel.startsWith("glm-4.7") ||
    lowerModel.startsWith("glm-5") ||
    lowerUrl.includes("api.z.ai") ||
    lowerUrl.includes("bigmodel.cn");
}

function throwZaiHttpError(status, errorText) {
  let detail = errorText;
  let businessCode = "";
  try {
    const parsed = JSON.parse(errorText);
    detail = parsed?.error?.message || parsed?.msg || parsed?.message || errorText;
    if (parsed?.error?.code !== undefined && parsed?.error?.code !== null) {
      businessCode = String(parsed.error.code);
    } else if (parsed?.code !== undefined && parsed?.code !== null) {
      businessCode = String(parsed.code);
    }
  } catch (_) {
    // Keep truncated raw text when body is not JSON
  }

  const safeDetail = redactSecrets(detail).slice(0, 300);
  const codeSuffix = businessCode ? ` [code ${businessCode}]` : "";

  if (status === 401 || ["1000", "1001", "1003", "1005"].includes(businessCode)) {
    throw new HttpsError("unauthenticated", `Z.AI authentication failed (HTTP ${status}${codeSuffix}): ${safeDetail}`);
  }
  if (status === 403 || businessCode === "1220") {
    throw new HttpsError("permission-denied", `Z.AI access denied (HTTP ${status}${codeSuffix}): ${safeDetail}`);
  }
  if (status === 429 || ["1113", "1302", "1305", "1308", "1309", "1310"].includes(businessCode)) {
    throw new HttpsError("resource-exhausted", `Z.AI rate limit or quota exceeded (HTTP ${status}${codeSuffix}): ${safeDetail}`);
  }
  throw new HttpsError("internal", `Z.AI API request failed (HTTP ${status}${codeSuffix}): ${safeDetail}`);
}

function shouldFallbackModel(status) {
  return status === 404 || status === 429 || status === 500 || status === 503;
}

async function callZaiChatRaw({ apiKey, payload, baseUrl }) {
  const cleanKey = String(apiKey || "").trim();
  if (!cleanKey || PLACEHOLDER_KEYS.has(cleanKey)) {
    throw new HttpsError(
      "failed-precondition",
      "ZAI_API_KEY is not configured in Firebase Secret Manager or backend/functions/.secret.local."
    );
  }

  let response;
  try {
    response = await fetch(getZaiEndpoint(baseUrl), {
      method: "POST",
      headers: {
        Authorization: `Bearer ${cleanKey}`,
        "Content-Type": "application/json"
      },
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS)
    });
  } catch (err) {
    if (err?.name === "TimeoutError" || err?.name === "AbortError") {
      throw new HttpsError("deadline-exceeded", "Timed out waiting for Z.AI response.");
    }
    throw new HttpsError("unavailable", `Unable to reach Z.AI service: ${redactSecrets(err?.message || "Network error")}`);
  }

  if (!response.ok) {
    const errorText = await response.text();
    return { ok: false, status: response.status, errorText };
  }

  try {
    const data = await response.json();
    return { ok: true, status: response.status, data };
  } catch (_) {
    throw new HttpsError("internal", "Z.AI returned malformed JSON payload.");
  }
}

async function callZaiWithFallback({ apiKey, model, payload, baseUrl }) {
  const first = await callZaiChatRaw({ apiKey, payload: { ...payload, model }, baseUrl });
  if (first.ok) return { data: first.data, usedModel: model };

  const fallbackModel = getFallbackModel(model);
  if (fallbackModel && shouldFallbackModel(first.status)) {
    const second = await callZaiChatRaw({ apiKey, payload: { ...payload, model: fallbackModel }, baseUrl });
    if (second.ok) return { data: second.data, usedModel: fallbackModel };
    throwZaiHttpError(second.status, second.errorText);
  }
  throwZaiHttpError(first.status, first.errorText);
}

function extractTextFromZaiData(data) {
  const msg = data?.choices?.[0]?.message;
  if (!msg) return "";
  if (typeof msg.content === "string") return msg.content;
  if (Array.isArray(msg.content)) {
    return msg.content
      .filter((part) => typeof part?.text === "string")
      .map((part) => part.text)
      .join("");
  }
  return "";
}

function extractSourcesFromZaiData(data) {
  const searchResults = Array.isArray(data?.web_search) ? data.web_search : [];
  const seen = new Set();
  const out = [];
  for (const item of searchResults) {
    const uri = typeof item?.link === "string"
      ? item.link.trim()
      : (typeof item?.uri === "string" ? item.uri.trim() : "");
    if (!uri || seen.has(uri)) continue;
    seen.add(uri);
    const title = typeof item?.title === "string" && item.title.trim() ? item.title.trim() : uri;
    out.push({ title, uri });
  }
  return out;
}

async function generateStructuredJson({
  apiKey,
  systemInstruction,
  prompt,
  temperature = 0.4,
  model,
  baseUrl
}) {
  const resolvedModel = resolveZaiModel({ requestedModel: model, mode: "BALANCED" });
  const resolvedBaseUrl = getZaiBaseUrl(baseUrl);
  const basePayload = {
    messages: [
      { role: "system", content: systemInstruction },
      { role: "user", content: prompt }
    ],
    temperature,
    max_tokens: 4096,
    stream: false
  };
  if (supportsThinkingToggle(resolvedModel, resolvedBaseUrl)) {
    basePayload.thinking = { type: "disabled" };
  }

  let data;
  try {
    const res = await callZaiWithFallback({
      apiKey,
      model: resolvedModel,
      baseUrl: resolvedBaseUrl,
      payload: {
        ...basePayload,
        response_format: { type: "json_object" }
      }
    });
    data = res.data;
  } catch (err) {
    const msg = String(err?.message || "").toLowerCase();
    if (err instanceof HttpsError && msg.includes("response_format")) {
      const retry = await callZaiWithFallback({
        apiKey,
        model: resolvedModel,
        baseUrl: resolvedBaseUrl,
        payload: basePayload
      });
      data = retry.data;
    } else {
      throw err;
    }
  }

  const text = extractTextFromZaiData(data);
  if (!text.trim()) {
    throw new HttpsError("internal", "Z.AI returned an empty structured response.");
  }
  try {
    return parseLooseJson(text);
  } catch (_) {
    throw new HttpsError("internal", "Z.AI structured response was not valid JSON.");
  }
}

async function generateCoachReply({
  apiKey,
  systemInstruction,
  history,
  message,
  model,
  mode = "BALANCED",
  useGoogleSearch = false,
  baseUrl
}) {
  const resolvedModel = resolveZaiModel({ requestedModel: model, mode });
  const resolvedBaseUrl = getZaiBaseUrl(baseUrl);
  const temperature = mode === "FAST" ? 0.5 : 0.7;

  const rawHistory = (Array.isArray(history) ? history : [])
    .filter((m) => typeof m?.content === "string" && m.content.trim().length > 0);
  const firstUserIdx = rawHistory.findIndex((m) => m.sender === "USER");
  const normalizedHistory = firstUserIdx >= 0 ? rawHistory.slice(firstUserIdx) : [];

  const messages = [
    ...(systemInstruction ? [{ role: "system", content: systemInstruction }] : []),
    ...normalizedHistory.map((m) => ({
      role: m.sender === "USER" ? "user" : "assistant",
      content: m.content
    })),
    { role: "user", content: message }
  ];

  const basePayload = {
    messages,
    temperature,
    max_tokens: mode === "DEEP" ? 4096 : 2048,
    stream: false
  };
  if (supportsThinkingToggle(resolvedModel, resolvedBaseUrl)) {
    basePayload.thinking = { type: mode === "DEEP" ? "enabled" : "disabled" };
  }

  let result;
  if (useGoogleSearch) {
    const withSearchPayload = {
      ...basePayload,
      model: resolvedModel,
      tools: [
        {
          type: "web_search",
          web_search: { enable: true, search_result: true }
        }
      ]
    };
    const withSearch = await callZaiChatRaw({
      apiKey,
      payload: withSearchPayload,
      baseUrl: resolvedBaseUrl
    });
    if (withSearch.ok) {
      result = { data: withSearch.data, usedModel: resolvedModel };
    } else if ([400, 403, 429].includes(withSearch.status)) {
      result = await callZaiWithFallback({
        apiKey,
        model: resolvedModel,
        payload: basePayload,
        baseUrl: resolvedBaseUrl
      });
    } else if (shouldFallbackModel(withSearch.status)) {
      result = await callZaiWithFallback({
        apiKey,
        model: resolvedModel,
        payload: basePayload,
        baseUrl: resolvedBaseUrl
      });
    } else {
      throwZaiHttpError(withSearch.status, withSearch.errorText);
    }
  } else {
    result = await callZaiWithFallback({
      apiKey,
      model: resolvedModel,
      payload: basePayload,
      baseUrl: resolvedBaseUrl
    });
  }

  const reply = extractTextFromZaiData(result.data);
  if (!reply.trim()) {
    throw new HttpsError("internal", "Z.AI returned an empty reply.");
  }
  return {
    reply,
    sources: extractSourcesFromZaiData(result.data),
    model: result.usedModel
  };
}

module.exports = {
  DEFAULT_ZAI_API_BASE_URL,
  DEFAULT_ZAI_MODEL,
  DEFAULT_ZAI_FAST_MODEL,
  ALLOWED_ZAI_MODELS,
  resolveZaiModel,
  generateStructuredJson,
  generateCoachReply,
  throwZaiHttpError
};
