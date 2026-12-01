# LifePath AI — AI & Cloud Functions API Documentation

LifePath AI supports live AI on Android via **Google Gemini (`GeminiAiService` with `gemini-3.5-flash-lite`, `gemini-3.6-flash`, and `gemini-3.5-transcribe`)** and **Z.AI / OpenAI-Compatible endpoints (`https://api.z.ai/api/paas/v4` with `glm-4.5` and `glm-4.5-air`)**, and also includes 8 matching **Firebase Cloud Functions Gen 2** callables in `/backend/functions/index.js` supporting both `ZAI_API_KEY` and `GEMINI_API_KEY`:

1. `breakdownGoal(title, description, category, targetDate)` -> Structured JSON roadmap (`suggestedTimeline`, `weeklyPlanSummary[]`, `milestones[]` with `tasks[]`). User reviews and approves before saving.
2. `generateDailyPlan(dateLabel)` -> Structured JSON schedule (`summary`, `tasks[]`) aligned with active goals and available daily hours.
3. `analysePerformance(periodDays)` -> Grounded analysis separating measured facts from AI strengths, improvement areas, patterns, and recommendations (`periodDays` in `7 | 10 | 30`).
4. `coachChat(message, history)` -> Grounded coaching reply referencing user's real goals, tasks, outdoor activities, and metrics. On Android, streamed live via `GeminiAiService.streamCoachChat` (including Google Search grounding when available on the configured tier).
5. `generateReport(periodDays)` -> Structured progress report saved to `/users/{userId}/ai_reports`. Refuses fabrication when historical data is empty.
6. `predictProgress(goalId)` -> Transparent pace forecast paired with deterministic linear-velocity estimation (`GoalPredictionEngine`).
7. `suggestRecovery(userContext)` -> Sustainable Smart Recovery schedule rebalancing missed/skipped tasks without overloading the next day.
8. `analyseOutdoorActivities()` -> Grounded analysis of saved GPS outdoor sessions and extracurricular activities (`summary`, `strengths[]`, `paceAndConsistencyTrends[]`, `participationPatterns[]`, `recommendations[]`). Never invents statistics.
