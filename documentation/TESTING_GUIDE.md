# LifePath AI — Testing Guide

## 1. Android JVM Unit Tests
Run unit tests for analytics, goal prediction, GPS sample filtering, route serialization, and summaries:
```bash
gradle :app:testDebugUnitTest --tests com.example.LifePathAnalyticsTest --tests com.example.OutdoorTrackingTest
```
Test suites:
- `app/src/test/java/com/example/LifePathAnalyticsTest.kt`
- `app/src/test/java/com/example/OutdoorTrackingTest.kt`

## 2. Firestore Security Rules Tests
Run the local zero-trust rules verification suite (all 5 suites including `outdoor_activities` owner-only isolation) against the Firestore emulator:
```bash
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```

## 3. Manual Verification Checklist
- **Auth & Onboarding**: Sign in with Google, complete the 7-question AI onboarding chat, and review your first roadmap.
- **Goals & Planner**: Create a goal, run AI Breakdown, approve selected milestones/tasks, complete or skip tasks, and test Smart Recovery.
- **AI Coach & Reports**: Ask grounded questions in AI Coach, generate a 7/10/30-day AI Report, and inspect measured vs AI sections.
- **Wellness & Focus**: Log hydration/sleep/workouts, run the Pomodoro Focus Timer, and inspect Android Usage Access transparency.
- **Outdoor GPS & Extracurricular**: Start/pause/resume/finish a GPS session, verify the visible tracking notification, view routes on the GPS Route Canvas (or Google Maps when `MAPS_API_KEY` is configured), log manual extracurricular activities, compare two sessions in Activity History, and run AI Outdoor Coach.
- **Settings**: Switch theme (System/Light/Dark), inspect Integration Status & Permissions Management, toggle reminders, trigger Sync Now, export JSON data, or sign out.
