package com.example.data.remote

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.di.AppContainer
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.UUID

const val GOOGLE_CONFIG_MISSING = "GOOGLE_CONFIG_MISSING"

data class AuthSession(
    val uid: String,
    val displayName: String,
    val email: String,
    val isGuest: Boolean = false
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Silent Auto-Sign-In on startup using GetGoogleIdOption exclusively.
 */
fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id).takeIf { it != "AI_STUDIO_CLIENT_ID_PLACEHOLDER" }
    } catch (_: Exception) {
        null
    }
    if (clientId.isNullOrBlank()) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val activityContext = context.findActivity() ?: context
            val cred = withTimeout(3_000L) {
                credentialManager.getCredential(activityContext, request).credential
            }
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                withTimeout(5_000L) {
                    Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                }
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (_: NoCredentialException) {
            onUnauthenticated()
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

/**
 * Interactive Google Sign-In using GetSignInWithGoogleOption exclusively.
 */
fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        null
    }

    if (clientId.isNullOrBlank() || clientId == "AI_STUDIO_CLIENT_ID_PLACEHOLDER") {
        onAuthError(GOOGLE_CONFIG_MISSING)
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val activity = context.findActivity()
                ?: throw IllegalStateException("Activity context required for Google Sign-In")
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type returned from Google Sign-In.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: NoCredentialException) {
            Log.w("Auth", "No Google account credentials available on device: ${e.message}", e)
            onAuthError("No Google account found on this device. Please add a Google account in Android Settings or use Continue as Guest.")
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            val msg = e.localizedMessage.orEmpty()
            if (msg.contains("10:") || msg.contains("16:") || msg.contains("DEVELOPER_ERROR")) {
                onAuthError(GOOGLE_CONFIG_MISSING)
            } else {
                onAuthError(msg.ifBlank { "Sign in failed. Please try again or continue as guest." })
            }
        }
    }
}

/**
 * Instant Guest / Demo Sign-In ensuring anyone can use the app immediately without Google account lock.
 */
fun signInAsGuest(
    context: Context,
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
    scope: CoroutineScope
) {
    scope.launch {
        try {
            // First attempt Firebase Anonymous Auth if available
            try {
                Firebase.auth.signInAnonymously().await()
                onSuccess()
                return@launch
            } catch (e: Exception) {
                Log.w("Auth", "Firebase Anonymous auth skipped or failed: ${e.message}")
            }

            // Fallback to local guest user session
            val preferences = AppContainer.getInstance(context).preferences
            val guestId = "guest_" + UUID.randomUUID().toString().replace("-", "").take(12)
            preferences.setGuestUserId(guestId)
            onSuccess()
        } catch (e: Exception) {
            Log.e("Auth", "Guest sign in failed", e)
            onError(e.localizedMessage ?: "Failed to sign in as guest.")
        }
    }
}

/**
 * Safe Sign-Out clearing Credential Manager, Firebase Auth, and local Guest session.
 */
fun signOutUser(
    context: Context? = null,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onBeforeSignOut: suspend () -> Unit = {},
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                onBeforeSignOut()
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                try {
                    context?.let { AppContainer.getInstance(it).preferences.setGuestUserId(null) }
                } catch (_: Exception) {}
                try {
                    Firebase.auth.signOut()
                } catch (_: Exception) {}
                onSignOutComplete()
            }
        }
    }
}
