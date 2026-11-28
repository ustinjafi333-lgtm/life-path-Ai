# LifePath AI Backend Setup (Firebase Cloud Functions Gen 2)

This optional server-side backend implements all 7 LifePath AI callable endpoints using **Node.js 22**, **Firebase Functions Gen 2**, and the official **`@google/genai`** SDK.

> Note: The Android app already runs live Gemini AI features out of the box via **Firebase AI Logic (`Firebase.ai`)** with App Check. Deploy this `/backend` project if you also want server-side Cloud Functions callable endpoints.

## Prerequisites
- Node.js 22+
- Firebase CLI (`npm install -g firebase-tools`)
- Firebase Blaze plan enabled on your Firebase project

## Deployment Steps
1. Select your Firebase project:
   ```bash
   cd backend
   firebase use <YOUR_FIREBASE_PROJECT_ID>
   ```
2. Install function dependencies:
   ```bash
   cd functions && npm install && cd ..
   ```
3. Store your Gemini API key in Firebase Secret Manager (never commit API keys):
   ```bash
   firebase functions:secrets:set GEMINI_API_KEY
   ```
4. (Optional) Configure the model name via environment variable (defaults to `gemini-4-hydrogen`):
   ```bash
   export GEMINI_MODEL="gemini-4-hydrogen"
   ```
5. Deploy all 7 callable functions:
   ```bash
   firebase deploy --only functions
   ```
