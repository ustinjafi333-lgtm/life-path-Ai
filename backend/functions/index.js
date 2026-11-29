const admin = require("firebase-admin");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");

const { generateStructuredJson, generateCoachReply } = require("./services/geminiService");
const { requireAuth, requireNonEmptyString, requirePeriodDays } = require("./validators/inputValidators");
const { LIFEPATH_COACH_SYSTEM_PROMPT, JSON_ROADMAP_SYSTEM_PROMPT } = require("./prompts/systemPrompts");
const { loadCompactUserContext } = require("./utils/firestoreContext");

admin.initializeApp();

const geminiApiKey = defineSecret("GEMINI_API_KEY");
const callableOptions = {
  region: "us-central1",
  secrets: [geminiApiKey],
  timeoutSeconds: 60,
  memory: "512MiB"
};

exports.breakdownGoal = onCall(callableOptions, async (request) => {
  const uid = requireAuth(request);
  const title = requireNonEmptyString(request.data?.title, "title", 120);
  const description = typeof request.data?.description === "string" ? request.data.description.slice(0, 1000) : "";
  const category = requireNonEmptyString(request.data?.category || "PERSONAL_GROWTH", "category", 60);
  const targetDate = requireNonEmptyString(request.data?.targetDate || "30 days", "targetDate", 40);

  const ctx = await loadCompactUserContext(uid, process.env.FIRESTORE_DATABASE_ID);
  const prompt = `Break down this goal into 3-5 milestones and actionable daily tasks (JSON with keys: suggestedTimeline, weeklyPlanSummary[], milestones[{title, description, targetWeek, tasks[{title, description, plannedMinutes, priority, dayOffset, scheduledTimeLabel}]}]).
Goal: ${title}
Description: ${description}
Category: ${category}
Target Date: ${targetDate}
User Profile Context: ${JSON.stringify(ctx.profile)}`;

  return generateStructuredJson({
    apiKey: geminiApiKey.value(),
    systemInstruction: JSON_ROADMAP_SYSTEM_PROMPT,
    prompt
  });
});

exports.generateDailyPlan = onCall(callableOptions, async (request) => {
  const uid = requireAuth(request);
  const dateLabel = requireNonEmptyString(request.data?.dateLabel, "dateLabel", 40);
  const ctx = await loadCompactUserContext(uid, process.env.FIRESTORE_DATABASE_ID);

  const prompt = `Generate a realistic daily schedule for ${dateLabel} (JSON with keys: summary, tasks[{title, description, plannedMinutes, priority, scheduledTimeLabel}]).
Active Goals: ${JSON.stringify(ctx.goals.filter((g) => g.status === "ACTIVE"))}
Existing Tasks: ${JSON.stringify(ctx.tasks.slice(0, 15))}
Available Daily Hours: ${ctx.profile?.availableDailyHours || 2}`;

  return generateStructuredJson({
    apiKey: geminiApiKey.value(),
    systemInstruction: JSON_ROADMAP_SYSTEM_PROMPT,
    prompt
  });
});

exports.analysePerformance = onCall(callableOptions, async (request) => {
  const uid = requireAuth(request);
  const periodDays = requirePeriodDays(request.data?.periodDays);
  const ctx = await loadCompactUserContext(uid, process.env.FIRESTORE_DATABASE_ID);

  const prompt = `Analyze the user's ${periodDays}-day performance strictly from this data. Never invent stats.
Return JSON: {hasSufficientData, strengths[], improvementAreas[], productivityPatterns[], recommendations[]}.
Context: ${JSON.stringify(ctx)}`;

  return generateStructuredJson({
    apiKey: geminiApiKey.value(),
    systemInstruction: LIFEPATH_COACH_SYSTEM_PROMPT,
    prompt
  });
});

exports.coachChat = onCall(callableOptions, async (request) => {
  const uid = requireAuth(request);
  const message = requireNonEmptyString(request.data?.message, "message", 2000);
  const history = Array.isArray(request.data?.history) ? request.data.history.slice(-12) : [];
  const ctx = await loadCompactUserContext(uid, process.env.FIRESTORE_DATABASE_ID);

  const systemInstruction = `${LIFEPATH_COACH_SYSTEM_PROMPT}\nUser Context: ${JSON.stringify(ctx)}`;
  const reply = await generateCoachReply({
    apiKey: geminiApiKey.value(),
    systemInstruction,
    history,
    message
  });

  return { reply };
});

exports.generateReport = onCall(callableOptions, async (request) => {
  const uid = requireAuth(request);
  const periodDays = requirePeriodDays(request.data?.periodDays);
  const ctx = await loadCompactUserContext(uid, process.env.FIRESTORE_DATABASE_ID);

  if (
    ctx.tasks.length === 0 &&
    ctx.focusRecords.length === 0 &&
    ctx.outdoorActivities.length === 0
  ) {
    throw new HttpsError("failed-precondition", "Insufficient historical activity to generate a report.");
  }

  const prompt = `Create a structured ${periodDays}-day progress report strictly grounded in this data.
Return JSON: {title, summary, strengths[], improvements[], obstacles[], recommendations[], nextPeriodPlan}.
Context: ${JSON.stringify(ctx)}`;

  return generateStructuredJson({
    apiKey: geminiApiKey.value(),
    systemInstruction: LIFEPATH_COACH_SYSTEM_PROMPT,
    prompt
  });
});

exports.predictProgress = onCall(callableOptions, async (request) => {
  const uid = requireAuth(request);
  const goalId = requireNonEmptyString(request.data?.goalId, "goalId", 120);
  const ctx = await loadCompactUserContext(uid, process.env.FIRESTORE_DATABASE_ID);
  const goal = ctx.goals.find((g) => g.id === goalId);
  if (!goal) {
    throw new HttpsError("not-found", "Goal not found.");
  }

  const prompt = `Provide transparent pace commentary and risk/adjustment advice for this goal (estimates only, never guarantees).
Return JSON: {potentialProblems[], suggestedAdjustments[], confidenceExplanation}.
Goal: ${JSON.stringify(goal)}
Related Tasks: ${JSON.stringify(ctx.tasks.filter((t) => t.goalId === goalId))}`;

  return generateStructuredJson({
    apiKey: geminiApiKey.value(),
    systemInstruction: LIFEPATH_COACH_SYSTEM_PROMPT,
    prompt
  });
});

exports.suggestRecovery = onCall(callableOptions, async (request) => {
  const uid = requireAuth(request);
  const userContext = typeof request.data?.userContext === "string" ? request.data.userContext.slice(0, 500) : "";
  const ctx = await loadCompactUserContext(uid, process.env.FIRESTORE_DATABASE_ID);

  const missed = ctx.tasks.filter((t) => t.status === "SKIPPED" || t.status === "PENDING").slice(0, 10);
  if (missed.length === 0) {
    throw new HttpsError("failed-precondition", "No missed or pending tasks require recovery.");
  }

  const prompt = `Create a sustainable Smart Recovery schedule without overloading tomorrow.
Return JSON: {explanation, adjustedTasks[{title, description, plannedMinutes, priority, dayOffset, scheduledTimeLabel}]}.
Missed/Pending Tasks: ${JSON.stringify(missed)}
User Note: ${userContext}`;

  return generateStructuredJson({
    apiKey: geminiApiKey.value(),
    systemInstruction: JSON_ROADMAP_SYSTEM_PROMPT,
    prompt
  });
});

exports.analyseOutdoorActivities = onCall(callableOptions, async (request) => {
  const uid = requireAuth(request);
  const ctx = await loadCompactUserContext(uid, process.env.FIRESTORE_DATABASE_ID);

  if (ctx.outdoorActivities.length === 0) {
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
Outdoor & Extracurricular Records: ${JSON.stringify(ctx.outdoorActivities)}`;

  return generateStructuredJson({
    apiKey: geminiApiKey.value(),
    systemInstruction: LIFEPATH_COACH_SYSTEM_PROMPT,
    prompt
  });
});
