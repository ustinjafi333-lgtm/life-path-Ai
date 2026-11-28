# LifePath AI — Firebase Setup Guide

## Provisioned Resources
- **Firebase Authentication**: Google Sign-In via Jetpack Credential Manager (`GetSignInWithGoogleOption` + `GetGoogleIdOption`).
- **Cloud Firestore**: Named database configured in `app/src/main/res/values/firebase_applet_config.xml` and secured by `/firestore.rules`.
- **Firebase AI Logic**: Live Gemini access via `Firebase.ai` protected by Firebase App Check (`AppCheckHelper.configureAppCheck` called first in `MainActivity.onCreate()`).
- **Configuration Files**: `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml` are provisioned automatically.

## Security Rules Verification
Local zero-trust Firestore rules tests live in `/firestore.test.js` and verify:
1. Unauthenticated access denial
2. Authenticated owner read/write approval
3. Cross-user access denial
4. Schema / payload tampering rejection
