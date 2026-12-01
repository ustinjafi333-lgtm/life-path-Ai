# LifePath AI — Project Architecture

## Overview
**LifePath AI – Your Personal AI Development Coach** (v1.0.0) is built with Kotlin, Jetpack Compose, Material Design 3, and MVVM + Clean Architecture.

## Layer Breakdown
- **Presentation (`com.example.presentation`, `com.example.navigation`, `com.example.ui`)**:
  - 24 Compose screens covering Auth/Onboarding, Home Dashboard, Goals, Milestones, Daily Planner, AI Coach, Reports & Analytics, Wellness, Focus & Screen Time, Focus Spots Map, Outdoor GPS Dashboard (with live Google Maps + built-in GPS Route Canvas fallback), Activity History & Session Comparison, Extracurricular Activity Manager, Profile, and Settings (with live Permissions Management and Gemini AI configuration).
  - `LifePathViewModel` exposes immutable `StateFlow` streams scoped to the authenticated user's `uid`.
  - Centralized Material 3 `LifePathTheme` (`Color.kt`, `Type.kt`, `Theme.kt`) with custom Poppins & Inter fonts and Canvas-based data & GPS route charts (`LifePathCharts.kt`, `GpsRouteCanvas.kt`).
- **Location & Tracking (`com.example.location`)**:
  - Play-policy-compliant `OutdoorTrackingService` (`foregroundServiceType="location"`, visible persistent notification with Stop Tracking action, no `ACCESS_BACKGROUND_LOCATION`) using Android Fused Location Provider, plus `NearbyPlacesHelper` (Google Places API New + Google Maps deep-link fallback).
- **Domain (`com.example.domain`)**:
  - Pure Kotlin models (`Models.kt`) and transparent statistical/GPS engines (`PerformanceAnalyticsEngine`, `GoalPredictionEngine`, `OutdoorMetricsEngine`).
- **Data (`com.example.data`)**:
  - **Local-First Cache**: Room database (`LifePathDatabase` v2) storing all 10 user-scoped entities for instant offline read/write, plus Jetpack DataStore (`PreferencesManager`) for theme, reminder preferences, and Gemini AI settings.
  - **Cloud Sync**: Cloud Firestore (`FirestoreDataSource`) targeting the provisioned named database with zero-trust Eight-Pillar `firestore.rules` and background synchronization (`SyncWorker`).
  - **Authentication**: Google Sign-In via Jetpack Credential Manager (`GoogleAuthHelper`) + Firebase Authentication.
  - **Live AI**: Google Gemini (`GeminiAiService` via `https://generativelanguage.googleapis.com/v1beta` for `gemini-3.5-flash-lite`, `gemini-3.6-flash`, and audio transcription) with offline-resilient local fallback, plus a matching `/backend/` Node.js 22 Cloud Functions Gen 2 implementation.
