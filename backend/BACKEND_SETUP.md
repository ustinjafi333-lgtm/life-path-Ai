# LifePath AI Backend Setup (Firebase Cloud Functions Gen 2)

This server-side backend implements all 8 LifePath AI callable endpoints using **Node.js 22**, **Firebase Functions Gen 2 (`us-central1`)**, and both **Z.AI GLM (`glm-4.5` / `glm-4.5-air` via `https://api.z.ai/api/paas/v4`)** and **Google Gemini (`gemini-3.5-flash-lite` / `gemini-3.6-flash`)**:

1. `breakdownGoal`
2. `generateDailyPlan`
3. `analysePerformance`
4. `coachChat`
5. `generateReport`
6. `predictProgress`
7. `suggestRecovery`
8. `analyseOutdoorActivities`

> Security: Keep `ZAI_API_KEY` and `GEMINI_API_KEY` on the server only (`backend/functions/.secret.local` for local emulator testing or Firebase Secret Manager for production). Never commit `.secret.local` or `.env` to version control.

## Prerequisites
- Node.js 22+
- Firebase CLI (`npx -y firebase-tools@latest --version`)
- Firebase Blaze billing plan when deploying Cloud Functions to production

## Named Firestore Database & App Check Configuration
Android binds Cloud Firestore to the named database configured in `app/src/main/res/values/firebase_applet_config.xml` and root `firebase.json` (`ai-studio-android-lifepath-a5e12c9b-7d7b-458d-9633-39953fab5f1a`).

Before running Cloud Functions emulators or deploying, copy the environment template:
```powershell
Copy-Item backend\functions\.env.example backend\functions\.env
```
- `FIRESTORE_DATABASE_ID`: Must match Android's `firestore_database_id` so Cloud Functions read/write the exact same Firestore database (leave empty only if using `(default)`).
- `ENFORCE_APP_CHECK`: Keep `false` during local emulator development; set to `true` before production enforcement only after verifying live Android clients send valid `X-Firebase-AppCheck` headers.
- `AI_PROVIDER`: `auto` (prefers `ZAI_API_KEY` when configured, else `GEMINI_API_KEY`), `zai`, or `gemini`.
- `ZAI_API_BASE_URL`: Defaults to `https://api.z.ai/api/paas/v4` (`ZAI_MODEL=glm-4.5`, `ZAI_FAST_MODEL=glm-4.5-air`).

## Local Firebase Emulator Testing
1. Configure local secrets (gitignored):
   ```powershell
   Copy-Item backend\functions\.secret.local.example backend\functions\.secret.local
   ```
   Set `ZAI_API_KEY` and/or `GEMINI_API_KEY` inside `backend/functions/.secret.local`.
2. Install dependencies if needed (`cd backend\functions; npm install`) and start emulators from `backend/`:
   ```powershell
   cd backend
   npx -y firebase-tools@latest emulators:start --only functions,firestore --project lifepath-ai-d1f72
   ```
   `backend/firebase.json` binds Functions on `0.0.0.0:5001` so both emulator and physical devices on LAN can connect:
   - **Android Studio Emulator:** `http://10.0.2.2:5001/lifepath-ai-d1f72/us-central1/coachChat`
   - **Physical Android Device (same Wi-Fi):** `http://<COMPUTER_LAN_IP>:5001/lifepath-ai-d1f72/us-central1/coachChat`
3. Enter that URL in the Android app under **Settings -> Gemini AI Intelligence**, tap **Test Backend**, and sign in with Firebase Authentication.

## Production Deployment Steps
1. Verify `backend/functions/.env` sets `FIRESTORE_DATABASE_ID` and `ENFORCE_APP_CHECK`.
2. Store your AI provider API keys in Firebase Secret Manager:
   ```powershell
   cd backend
   npx -y firebase-tools@latest functions:secrets:set ZAI_API_KEY --project lifepath-ai-d1f72
   npx -y firebase-tools@latest functions:secrets:set GEMINI_API_KEY --project lifepath-ai-d1f72
   ```
3. Deploy Cloud Functions only after explicit approval:
   ```powershell
   npx -y firebase-tools@latest deploy --only functions --project lifepath-ai-d1f72
   ```
4. Configure the HTTPS endpoint in the Android app (`https://us-central1-lifepath-ai-d1f72.cloudfunctions.net/coachChat`).
