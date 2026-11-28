const { HttpsError } = require("firebase-functions/v2/https");

function requireAuth(request) {
  if (!request.auth || !request.auth.uid) {
    throw new HttpsError("unauthenticated", "Authentication is required to invoke LifePath AI functions.");
  }
  return request.auth.uid;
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

function requirePeriodDays(value) {
  const num = Number(value);
  if (![7, 10, 30].includes(num)) {
    throw new HttpsError("invalid-argument", "periodDays must be 7, 10, or 30.");
  }
  return num;
}

module.exports = {
  requireAuth,
  requireNonEmptyString,
  requirePeriodDays
};
