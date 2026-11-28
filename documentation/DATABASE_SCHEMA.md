# LifePath AI — Database Schema

## Cloud Firestore Hierarchy (User-Scoped)
All records live strictly under `/users/{userId}` and are enforced by `firestore.rules` (`request.auth.uid == userId`).

1. `/users/{userId}` — `UserProfile` (displayName, email, onboardingCompleted, availableDailyHours, preferredTimeOfDay, ambition, mainGoalsSummary, currentSkills, challenges, focusAreas[], aiTone, createdAt, updatedAt)
2. `/users/{userId}/goals/{goalId}` — `Goal` (title, description, category, priority, status, startDateEpochDay, targetDateEpochDay, completionPercent, aiSummary, createdAt, updatedAt)
3. `/users/{userId}/milestones/{milestoneId}` — `Milestone` (goalId, title, description, orderIndex, completed, targetDateEpochDay, createdAt, updatedAt)
4. `/users/{userId}/tasks/{taskId}` — `DailyTask` (goalId, milestoneId, title, description, category, scheduledDateEpochDay, scheduledTimeLabel, plannedMinutes, actualMinutes, priority, status, notes, createdAt, updatedAt)
5. `/users/{userId}/activity_logs/{logId}` — `ActivityLog` (goalId, taskId, title, category, dateEpochDay, plannedMinutes, actualMinutes, status, notes, createdAt, updatedAt)
6. `/users/{userId}/wellness_logs/{logId}` — `WellnessLog` (logType, title, dateEpochDay, valueAmount, unit, notes, createdAt, updatedAt)
7. `/users/{userId}/focus_records/{recordId}` — `FocusRecord` (goalId, recordType, title, dateEpochDay, durationMinutes, notes, createdAt, updatedAt)
8. `/users/{userId}/ai_reports/{reportId}` — `AiReport` (periodDays, title, summary, completionRate, completedCount, pendingCount, skippedCount, totalFocusMinutes, strengths[], improvements[], obstacles[], recommendations[], nextPeriodPlan, createdAt, updatedAt)
9. `/users/{userId}/coach_messages/{messageId}` — `CoachMessage` (conversationId, sender, content, createdAt, updatedAt)

## Room Local Database (`LifePathDatabase`)
Mirrors all 9 entities with a `syncState` column (`PENDING`, `SYNCED`, `FAILED`) enabling offline-first writes and transparent cloud synchronization.
