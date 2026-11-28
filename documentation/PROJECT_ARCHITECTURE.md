# LifePath AI — Project Architecture

## Overview
**LifePath AI – Your Personal AI Development Coach** (v1.0.0) is built with Kotlin, Jetpack Compose, Material Design 3, and MVVM + Clean Architecture.

## Layer Breakdown
- **Presentation (`com.example.presentation`, `com.example.navigation`, `com.example.ui`)**:
  - 20 Compose screens covering Auth/Onboarding, Home Dashboard, Goals, Milestones, Daily Planner, AI Coach, Reports & Analytics, Wellness, Focus & Screen Time, Profile, and Settings.
  - `LifePathViewModel` exposes immutable `StateFlow` streams scoped to the authenticated user's `uid`.
  - Centralized Material 3 `LifePathTheme` (`Color.kt`, `Type.kt`, `Theme.kt`) with custom Poppins & Inter fonts and Canvas-based data charts (`LifePathCharts.kt`).
- **Domain (`com.example.domain`)**:
  - Pure Kotlin models (`Models.kt`) and transparent statistical engines (`PerformanceAnalyticsEngine`, `GoalPredictionEngine`).
- **Data (`com.example.data`)**:
  - **Local-First Cache**: Room database (`LifePathDatabase`) storing all 9 user-scoped entities for instant offline read/write, plus Jetpack DataStore (`PreferencesManager`) for theme and reminder preferences.
  - **Cloud Sync**: Cloud Firestore (`FirestoreDataSource`) targeting the provisioned named database with zero-trust Eight-Pillar `firestore.rules` and background synchronization (`SyncWorker`).
  - **Authentication**: Google Sign-In via Jetpack Credential Manager (`GoogleAuthHelper`) + Firebase Authentication.
  - **Live AI**: Firebase AI Logic (`FirebaseAiService` via `Firebase.ai`) protected by Firebase App Check (`AppCheckHelper`), plus a separate `/backend/` Node.js 22 Cloud Functions Gen 2 implementation.
