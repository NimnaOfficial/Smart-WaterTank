package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

@Immutable
data class CloudAuthUser(
    val uid: String = "",
    val email: String = "",
    val displayName: String = ""
) {
    val isSignedIn: Boolean get() = uid.isNotBlank()
}

fun FirebaseUser?.toCloudAuthUser(): CloudAuthUser =
    if (this == null) CloudAuthUser()
    else CloudAuthUser(
        uid = uid,
        email = email.orEmpty(),
        displayName = displayName.orEmpty()
    )

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    trySend(currentUser)
    awaitClose { removeAuthStateListener(listener) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Silent startup credential restoration using GetGoogleIdOption (single option per request).
 */
fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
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
            val activity = context.findActivity() ?: context
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

/**
 * Interactive Google Sign-In using GetSignInWithGoogleOption (single option per request for API 36 safety).
 */
fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit = {}
) {
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    val activity = context.findActivity()
    if (activity == null) {
        onAuthError("Unable to resolve Activity context for Google Sign-In")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type returned by Google Sign-In")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(mapFirebaseAuthError(e))
        }
    }
}

private val EMAIL_PATTERN = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

fun validateEmailAddress(rawEmail: String): String? {
    val email = rawEmail.trim()
    if (email.isEmpty()) return "Enter your account email address."
    if (email.length > 254 || !EMAIL_PATTERN.matches(email)) {
        return "Enter a valid email address."
    }
    return null
}

fun validateEmailPasswordSignIn(rawEmail: String, rawPassword: String): String? {
    validateEmailAddress(rawEmail)?.let { return it }
    if (rawPassword.isEmpty()) return "Enter your account password."
    if (rawPassword.length < 6) return "Password must be at least 6 characters."
    return null
}

fun mapFirebaseAuthError(error: Throwable): String {
    return when (error) {
        is FirebaseAuthInvalidUserException ->
            "No account found for this email address."
        is FirebaseAuthInvalidCredentialsException ->
            "Incorrect email or password. Please check your credentials."
        is FirebaseNetworkException ->
            "Network unavailable. Check your internet connection and try again."
        is FirebaseTooManyRequestsException ->
            "Too many attempts. Wait a moment before trying again."
        else -> {
            val msg = error.localizedMessage.orEmpty()
            when {
                msg.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ->
                    "Email/Password sign-in is disabled in Firebase Console."
                msg.contains("INVALID_LOGIN_CREDENTIALS", ignoreCase = true) ||
                    msg.contains("WRONG_PASSWORD", ignoreCase = true) ->
                    "Incorrect email or password. Please check your credentials."
                msg.isNotBlank() -> msg
                else -> "Authentication failed. Please try again."
            }
        }
    }
}

/**
 * Interactive Firebase Email & Password sign-in for operators using an Email/Password IoT account.
 */
fun onEmailPasswordSignInClicked(
    email: String,
    password: String,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit
) {
    val validationError = validateEmailPasswordSignIn(email, password)
    if (validationError != null) {
        onAuthError(validationError)
        return
    }
    val cleanEmail = email.trim()
    scope.launch {
        try {
            Firebase.auth.signInWithEmailAndPassword(cleanEmail, password).await()
            onAuthSuccess()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "Email/Password sign-in failed", e)
            onAuthError(mapFirebaseAuthError(e))
        }
    }
}

/**
 * Sends a Firebase password reset link to the specified account email.
 */
fun onForgotPasswordClicked(
    email: String,
    scope: CoroutineScope,
    onResetSent: (String) -> Unit,
    onResetError: (String) -> Unit
) {
    val validationError = validateEmailAddress(email)
    if (validationError != null) {
        onResetError(validationError)
        return
    }
    val cleanEmail = email.trim()
    scope.launch {
        try {
            Firebase.auth.sendPasswordResetEmail(cleanEmail).await()
            onResetSent("Password reset link sent to $cleanEmail")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Auth", "Password reset failed", e)
            onResetError(mapFirebaseAuthError(e))
        }
    }
}

/**
 * Detaches Firestore listeners BEFORE clearing Credential Manager state and signing out,
 * wrapped inside NonCancellable to avoid PERMISSION_DENIED races on UI teardown.
 */
fun signOutSafely(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onBeforeSignOut: () -> Unit,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            onBeforeSignOut()
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}
