const admin = require("firebase-admin");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");

const geminiService = require("./services/geminiService");
const zaiService = require("./services/zaiService");
const {
  requireAuth,
  requireAppCheckIfEnforced,
  requireNonEmptyString,
  optionalString,
  requirePeriodDays,
  sanitizeCoachHistory,
  normalizeAiProvider
} = require("./validators/inputValidators");
const { LIFEPATH_COACH_SYSTEM_PROMPT, JSON_ROADMAP_SYSTEM_PROMPT } = require("./prompts/systemPrompts");
const { loadCompactUserContext, resolveConfiguredDatabaseId } = require("./utils/firestoreContext");

if (!admin.apps.length) {
  admin.initializeApp();
}

const geminiApiKey = defineSecret("GEMINI_API_KEY");
const zaiApiKey = defineSecret("ZAI_API_KEY");
const callableOptions = {
  region: "us-central1",
  secrets: [geminiApiKey, zaiApiKey],
  enforceAppCheck: process.env.ENFORCE_APP_CHECK === "true",
  timeoutSeconds: 60,
  memory: "512MiB"
};

const PLACEHOLDER_API_KEYS = new Set([
  "YOUR_GEMINI_API_KEY",
  "YOUR_ZAI_API_KEY",
  "YOUR_OPENAI_API_KEY"
]);

function authorizeCallable(request) {
  requireAppCheckIfEnforced(request);
  return requireAuth(request);
}

function readSecretOrEnv(secretParam, envVarName) {
  try {
    const val = secretParam.value();
    if (typeof val === "string" && val.trim()) return val.trim();
  } catch (_) {
    // Expected during local unit tests outside Firebase Functions runtime
  }
  const envVal = process.env[envVarName];
  return typeof envVal === "string" ? envVal.trim() : "";
}

function getApiKey() {
  return readSecretOrEnv(geminiApiKey, "GEMINI_API_KEY");
}

function getZaiApiKey() {
  return readSecretOrEnv(zaiApiKey, "ZAI_API_KEY");
}

function isUsableApiKey(raw) {
  const clean = String(raw || "").trim();
  return clean.length > 0 && !PLACEHOLDER_API_KEYS.has(clean);
}

function resolveAiTarget(requestedProvider) {
  const requested = normalizeAiProvider(requestedProvider);
  const envRaw = typeof process.env.AI_PROVIDER === "string" ? process.env.AI_PROVIDER.trim().toLowerCase() : "";
  const envProvider = ["zai", "z.ai", "glm", "openai_compatible", "openai-compatible"].includes(envRaw)
    ? "zai"
    : envRaw === "gemini"
      ? "gemini"
      : "auto";

  const zaiKey = getZaiApiKey();
  const geminiKey = getApiKey();
  const hasZai = isUsableApiKey(zaiKey);
  const hasGemini = isUsableApiKey(geminiKey);

  let selected = requested !== "auto" ? requested : envProvider;
  if (selected === "auto") {
    if (hasZai) {
      selected = "zai";
    } else if (hasGemini) {
      selected = "gemini";
    } else {
      throw new HttpsError(
        "failed-precondition",
        "Neither ZAI_API_KEY nor GEMINI_API_KEY is configured in Firebase Secret Manager or backend/functions/.secret.local."
      );
    }
  }

  if (selected === "zai") {
    return { provider: "zai", apiKey: zaiKey, service: zaiService };
  }
  return { provider: "gemini", apiKey: geminiKey, service: geminiService };
}

function executeStructuredJson(request, { systemInstruction, prompt }) {
  const target = resolveAiTarget(request.data?.provider);
  const requestedModel = typeof request.data?.model === "string" ? request.data.model.trim() : undefined;
  if (target.provider === "zai") {
    return target.service.generateStructuredJson({
      apiKey: target.apiKey,
      systemInstruction,
      prompt,
      model: requestedModel
    });
  }
  return target.service.generateStructuredJson({
    apiKey: target.apiKey,
    systemInstruction,
    prompt
  });
}

async function safeLoadUserContext(uid, callerName) {
  let timer = null;
  try {
    const timeoutPromise = new Promise((_, reject) => {
      timer = setTimeout(() => reject(new Error("Firestore context lookup timed out")), 2500);
    });
    return await Promise.race([
      loadCompactUserContext(uid, resolveConfiguredDatabaseId()),
      timeoutPromise
    ]);
  } catch (err) {
    console.warn(`Unable to load Firestore context in ${callerName}; using client context if provided: ${err.message}`);
    return {
      profile: {},
      goals: [],
      tasks: [],
      focusRecords: [],
      outdoorActivities: []
    };
  } finally {
    if (timer) clearTimeout(timer);
  }
}

function hasMeasuredClientActivity(summary) {
  if (!summary || typeof summary !== "object") return false;
  return Number(summary.totalPlanned || 0) > 0 ||
    Number(summary.totalFocusMinutes || 0) > 0 ||
    Number(summary.totalSessions || 0) > 0;
}

exports.breakdownGoal = onCall(callableOptions, async (request) => {
  const uid = authorizeCallable(request);
  const title = requireNonEmptyString(request.data?.title, "title", 120);
  const description = optionalString(request.data?.description, 1000);
  const category = requireNonEmptyString(request.data?.category || "PERSONAL_GROWTH", "category", 60);
  const targetDate = requireNonEmptyString(request.data?.targetDate || "30 days", "targetDate", 40);
  const clientProfile = request.data?.profileContext && typeof request.data.profileContext === "object"
    ? request.data.profileContext
    : null;

  const ctx = await safeLoadUserContext(uid, "breakdownGoal");
  const profileContext = Object.keys(ctx.profile || {}).length > 0 ? ctx.profile : (clientProfile || {});

  const prompt = `Break down this goal into 3-5 milestones and actionable daily tasks (JSON with keys: suggestedTimeline, weeklyPlanSummary[], milestones[{title, description, targetWeek, tasks[{title, description, plannedMinutes, priority, dayOffset, scheduledTimeLabel}]}]).
Goal: ${title}
Description: ${description}
Category: ${category}
Target Date: ${targetDate}
User Profile Context: ${JSON.stringify(profileContext)}`;

  return executeStructuredJson(request, {
    systemInstruction: JSON_ROADMAP_SYSTEM_PROMPT,
    prompt
  });
});

exports.generateDailyPlan = onCall(callableOptions, async (request) => {
  const uid = authorizeCallable(request);
  const dateLabel = requireNonEmptyString(request.data?.dateLabel, "dateLabel", 40);
  const ctx = await safeLoadUserContext(uid, "generateDailyPlan");

  const firestoreActiveGoals = ctx.goals.filter((g) => g.status === "ACTIVE");
  const activeGoals = firestoreActiveGoals.length > 0
    ? firestoreActiveGoals
    : (Array.isArray(request.data?.activeGoals) ? request.data.activeGoals.slice(0, 6) : []);
  const existingTasks = ctx.tasks.length > 0
    ? ctx.tasks.slice(0, 15)
    : (Array.isArray(request.data?.existingTasks) ? request.data.existingTasks.slice(0, 10) : []);
  const availableHours = Number(ctx.profile?.availableDailyHours || request.data?.availableDailyHours || 2);
  const preferredTime = optionalString(ctx.profile?.preferredTimeOfDay || request.data?.preferredTime || "Morning", 40);

  const prompt = `Generate a realistic daily schedule for ${dateLabel} (JSON with keys: summary, tasks[{title, description, plannedMinutes, priority, scheduledTimeLabel}]).
Active Goals: ${JSON.stringify(activeGoals)}
Existing Tasks: ${JSON.stringify(existingTasks)}
Available Daily Hours: ${availableHours}
Preferred Time: ${preferredTime}`;

  return executeStructuredJson(request, {
    systemInstruction: JSON_ROADMAP_SYSTEM_PROMPT,
    prompt
  });
});

exports.analysePerformance = onCall(callableOptions, async (request) => {
  const uid = authorizeCallable(request);
  const periodDays = requirePeriodDays(request.data?.periodDays);
  const ctx = await safeLoadUserContext(uid, "analysePerformance");
  const measuredSummary = request.data?.measuredSummary && typeof request.data.measuredSummary === "object"
    ? request.data.measuredSummary
    : null;
  const clientGoals = Array.isArray(request.data?.activeGoals) ? request.data.activeGoals.slice(0, 6) : [];
  const aiTone = optionalString(request.data?.aiTone || ctx.profile?.aiTone || "", 40);

  const hasFirestoreData = ctx.tasks.length > 0 || ctx.focusRecords.length > 0;
  if (!hasFirestoreData && !hasMeasuredClientActivity(measuredSummary)) {
    return {
      hasSufficientData: false,
      strengths: [],
      improvementAreas: [],
      productivityPatterns: [],
      recommendations: ["Log tasks or focus sessions to unlock performance analysis based on your real history."]
    };
  }

  const prompt = `Analyze the user's ${periodDays}-day performance strictly from this measured data. Never invent stats.
Return JSON: {hasSufficientData, strengths[], improvementAreas[], productivityPatterns[], recommendations[]}.
Coaching Tone: ${aiTone || "Encouraging"}
Firestore Context: ${JSON.stringify(ctx)}
Client Measured Summary: ${JSON.stringify(measuredSummary || {})}
Active Goals Summary: ${JSON.stringify(clientGoals)}`;

  return executeStructuredJson(request, {
    systemInstruction: LIFEPATH_COACH_SYSTEM_PROMPT,
    prompt
  });
});

exports.coachChat = onCall(callableOptions, async (request) => {
  const uid = authorizeCallable(request);
  const message = requireNonEmptyString(request.data?.message, "message", 2000);
  const history = sanitizeCoachHistory(request.data?.history, 10);
  const target = resolveAiTarget(request.data?.provider);

  const mode = typeof request.data?.mode === "string" && ["FAST", "BALANCED", "DEEP"].includes(request.data.mode)
    ? request.data.mode
    : "BALANCED";
  const useGoogleSearch = Boolean(request.data?.useGoogleSearch);
  const clientContextSummary = optionalString(request.data?.contextSummary, 4000);

  const firestoreCtx = await safeLoadUserContext(uid, "coachChat");
  const modeGuidance = mode === "FAST"
    ? "Response style: concise, direct, and easy to scan."
    : mode === "DEEP"
      ? "Response style: thorough, nuanced analysis with actionable structure and thoughtful follow-up questions."
      : "Response style: practical, structured, and balanced.";
  const searchHonestyNote = useGoogleSearch
    ? "Study Resources requested: Recommend reputable, established learning resources and helpful search queries without fabricating unverified URLs."
    : "";

  const systemInstruction = [
    LIFEPATH_COACH_SYSTEM_PROMPT,
    modeGuidance,
    searchHonestyNote,
    clientContextSummary ? `Client Context Summary:\n${clientContextSummary}` : "",
    `Firestore Context:\n${JSON.stringify(firestoreCtx)}`
  ].filter(Boolean).join("\n\n");

  if (target.provider === "zai") {
    const requestedModel = typeof request.data?.model === "string" ? request.data.model.trim() : undefined;
    const result = await target.service.generateCoachReply({
      apiKey: target.apiKey,
      systemInstruction,
      history,
      message,
      model: requestedModel,
      mode,
      useGoogleSearch
    });
    return {
      reply: result.reply,
      sources: result.sources,
      provider: "zai",
      model: result.model
    };
  }

  const allowedModels = ["gemini-3.5-flash-lite", "gemini-3.6-flash", "gemini-3.8-flash"];
  const requestedModel = typeof request.data?.model === "string" && allowedModels.includes(request.data.model)
    ? request.data.model
    : undefined;
  const result = await target.service.generateCoachReply({
    apiKey: target.apiKey,
    systemInstruction,
    history,
    message,
    model: requestedModel,
    mode,
    useGoogleSearch
  });

  return {
    reply: result.reply,
    sources: result.sources,
    provider: "gemini",
    model: requestedModel || target.service.DEFAULT_MODEL
  };
});

exports.generateReport = onCall(callableOptions, async (request) => {
  const uid = authorizeCallable(request);
  const periodDays = requirePeriodDays(request.data?.periodDays);
  const ctx = await safeLoadUserContext(uid, "generateReport");
  const measuredSummary = request.data?.measuredSummary && typeof request.data.measuredSummary === "object"
    ? request.data.measuredSummary
    : null;
  const clientGoals = Array.isArray(request.data?.goals) ? request.data.goals.slice(0, 6) : [];

  const hasFirestoreData = ctx.tasks.length > 0 || ctx.focusRecords.length > 0 || ctx.outdoorActivities.length > 0;
  if (!hasFirestoreData && !hasMeasuredClientActivity(measuredSummary)) {
    throw new HttpsError("failed-precondition", "Insufficient historical activity to generate a report.");
  }

  const prompt = `Create a structured ${periodDays}-day progress report strictly grounded in this measured data. Never invent metrics.
Return JSON: {title, summary, strengths[], improvements[], obstacles[], recommendations[], nextPeriodPlan}.
Firestore Context: ${JSON.stringify(ctx)}
Client Measured Summary: ${JSON.stringify(measuredSummary || {})}
Goals: ${JSON.stringify(clientGoals)}`;

  return executeStructuredJson(request, {
    systemInstruction: LIFEPATH_COACH_SYSTEM_PROMPT,
    prompt
  });
});

exports.predictProgress = onCall(callableOptions, async (request) => {
  const uid = authorizeCallable(request);
  const goalId = requireNonEmptyString(request.data?.goalId, "goalId", 120);
  const ctx = await safeLoadUserContext(uid, "predictProgress");
  const goal = ctx.goals.find((g) => g.id === goalId);
  const goalSnapshot = request.data?.goalSnapshot && typeof request.data.goalSnapshot === "object"
    ? request.data.goalSnapshot
    : null;

  if (!goal && !goalSnapshot) {
    throw new HttpsError("not-found", "Goal not found.");
  }

  const prompt = `Provide transparent pace commentary and risk/adjustment advice for this goal (estimates only, never guarantees).
Return JSON: {potentialProblems[], suggestedAdjustments[], confidenceExplanation}.
Goal: ${JSON.stringify(goal || goalSnapshot)}
Goal Snapshot: ${JSON.stringify(goalSnapshot || {})}
Related Tasks: ${JSON.stringify(ctx.tasks.filter((t) => t.goalId === goalId))}`;

  return executeStructuredJson(request, {
    systemInstruction: LIFEPATH_COACH_SYSTEM_PROMPT,
    prompt
  });
});

exports.suggestRecovery = onCall(callableOptions, async (request) => {
  const uid = authorizeCallable(request);
  const userContext = optionalString(request.data?.userContext, 500);
  const goalTitle = optionalString(request.data?.goalTitle, 140);
  const clientMissed = Array.isArray(request.data?.missedTasks) ? request.data.missedTasks.slice(0, 10) : [];
  const ctx = await safeLoadUserContext(uid, "suggestRecovery");

  const firestoreMissed = ctx.tasks.filter((t) => t.status === "SKIPPED" || t.status === "PENDING").slice(0, 10);
  const missed = clientMissed.length > 0 ? clientMissed : firestoreMissed;
  if (missed.length === 0) {
    throw new HttpsError("failed-precondition", "No missed or pending tasks require recovery.");
  }

  const availableHours = Number(ctx.profile?.availableDailyHours || request.data?.availableDailyHours || 2);
  const prompt = `Create a sustainable Smart Recovery schedule without overloading tomorrow.
Return JSON: {explanation, adjustedTasks[{title, description, plannedMinutes, priority, dayOffset, scheduledTimeLabel}]}.
Related Goal: ${goalTitle || "Daily Planner"}
Available Daily Hours: ${availableHours}
Missed/Pending Tasks: ${JSON.stringify(missed)}
User Note: ${userContext}`;

  return executeStructuredJson(request, {
    systemInstruction: JSON_ROADMAP_SYSTEM_PROMPT,
    prompt
  });
});

exports.analyseOutdoorActivities = onCall(callableOptions, async (request) => {
  const uid = authorizeCallable(request);
  const ctx = await safeLoadUserContext(uid, "analyseOutdoorActivities");
  const measuredSummary = request.data?.measuredSummary && typeof request.data.measuredSummary === "object"
    ? request.data.measuredSummary
    : null;
  const clientRecords = Array.isArray(request.data?.outdoorRecords) ? request.data.outdoorRecords.slice(0, 15) : [];

  if (ctx.outdoorActivities.length === 0 && clientRecords.length === 0) {
    return {
      summary: "No saved outdoor GPS sessions or extracurricular activities yet. Record at least one activity to unlock personalized outdoor coaching.",
      strengths: [],
      paceAndConsistencyTrends: [],
      participationPatterns: [],
      recommendations: [
        "Start a short GPS walk, run, ride, or hike—or manually log an extracurricular session—to begin tracking real trends."
      ]
    };
  }

  const prompt = `Analyse the user's real saved outdoor GPS sessions and extracurricular activities.
Never invent statistics; note that GPS distance/pace values are estimates. Keep guidance balanced, encouraging, and non-medical.
Return JSON: {summary, strengths[], paceAndConsistencyTrends[], participationPatterns[], recommendations[]}.
Active Goals: ${JSON.stringify(ctx.goals.filter((g) => g.status === "ACTIVE"))}
Client Measured Summary: ${JSON.stringify(measuredSummary || {})}
Outdoor & Extracurricular Records: ${JSON.stringify(ctx.outdoorActivities.length > 0 ? ctx.outdoorActivities : clientRecords)}`;

  return executeStructuredJson(request, {
    systemInstruction: LIFEPATH_COACH_SYSTEM_PROMPT,
    prompt
  });
});
