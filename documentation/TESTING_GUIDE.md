# LifePath AI — Testing Guide

## 1. Android JVM Unit Tests
Run unit tests for analytics, goal prediction, and enum parsers:
```bash
gradle :app:testDebugUnitTest
```
Test suite location: `app/src/test/java/com/example/LifePathAnalyticsTest.kt`.

## 2. Firestore Security Rules Tests
Run the local zero-trust rules verification suite against the Firestore emulator:
```bash
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```

## 3. Manual Verification Checklist
- **Auth & Onboarding**: Sign in with Google, complete the 7-question AI onboarding chat, and review your first roadmap.
- **Goals & Planner**: Create a goal, run AI Breakdown, approve selected milestones/tasks, complete or skip tasks, and test Smart Recovery.
- **AI Coach & Reports**: Ask grounded questions in AI Coach, generate a 7/10/30-day AI Report, and inspect measured vs AI sections.
- **Wellness & Focus**: Log hydration/sleep/workouts, run the Pomodoro Focus Timer, and inspect Android Usage Access transparency.
- **Settings**: Switch theme (System/Light/Dark), toggle reminders, trigger Sync Now, export JSON data, or sign out.
