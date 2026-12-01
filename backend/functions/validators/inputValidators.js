const { HttpsError } = require("firebase-functions/v2/https");

function requireAuth(request) {
  if (!request.auth || !request.auth.uid) {
    throw new HttpsError("unauthenticated", "Authentication is required to invoke LifePath AI functions.");
  }
  const claimedUserId = request.data?.userId ?? request.data?.uid;
  if (claimedUserId !== undefined && claimedUserId !== null && String(claimedUserId).trim() !== request.auth.uid) {
    throw new HttpsError("permission-denied", "Client-supplied user identifier does not match authenticated identity.");
  }
  return request.auth.uid;
}

function isAppCheckEnforced() {
  return process.env.ENFORCE_APP_CHECK === "true" && process.env.FUNCTIONS_EMULATOR !== "true";
}

function requireAppCheckIfEnforced(request) {
  if (!isAppCheckEnforced()) return;
  if (!request.app || !request.app.appId) {
    throw new HttpsError("failed-precondition", "Valid Firebase App Check verification is required.");
  }
}

function requireNonEmptyString(value, fieldName, maxLen = 500) {
  if (typeof value !== "string" || value.trim().length === 0) {
    throw new HttpsError("invalid-argument", `${fieldName} must be a non-empty string.`);
  }
  const trimmed = value.trim();
  if (trimmed.length > maxLen) {
    throw new HttpsError("invalid-argument", `${fieldName} exceeds maximum length (${maxLen}).`);
  }
  return trimmed;
}

function optionalString(value, maxLen = 500) {
  if (typeof value !== "string") return "";
  return value.trim().slice(0, maxLen);
}

function requirePeriodDays(value) {
  const num = Number(value);
  if (![7, 10, 30].includes(num)) {
    throw new HttpsError("invalid-argument", "periodDays must be 7, 10, or 30.");
  }
  return num;
}

function sanitizeCoachHistory(rawHistory, maxItems = 10) {
  if (!Array.isArray(rawHistory)) return [];
  return rawHistory
    .filter((m) => m && typeof m.content === "string" && m.content.trim().length > 0)
    .slice(-maxItems)
    .map((m) => ({
      sender: m.sender === "USER" ? "USER" : "COACH",
      content: m.content.trim().slice(0, 2000)
    }));
}

function normalizeAiProvider(rawProvider) {
  if (rawProvider === undefined || rawProvider === null || rawProvider === "") {
    return "auto";
  }
  if (typeof rawProvider !== "string") {
    throw new HttpsError("invalid-argument", "provider must be a string.");
  }
  const normalized = rawProvider.trim().toLowerCase();
  if (!normalized || normalized === "auto") return "auto";
  if (normalized === "gemini") return "gemini";
  if (["zai", "z.ai", "glm", "openai_compatible", "openai-compatible"].includes(normalized)) {
    return "zai";
  }
  throw new HttpsError("invalid-argument", "Unsupported AI provider. Use 'auto', 'zai', or 'gemini'.");
}

module.exports = {
  requireAuth,
  isAppCheckEnforced,
  requireAppCheckIfEnforced,
  requireNonEmptyString,
  optionalString,
  requirePeriodDays,
  sanitizeCoachHistory,
  normalizeAiProvider
};
