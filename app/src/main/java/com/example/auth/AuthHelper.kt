package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun resolveWebClientId(context: Context): String? {
    val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
    return if (resId != 0) context.getString(resId).takeIf { it.isNotBlank() } else null
}

@Suppress("DEPRECATION")
private fun getRuntimeSha1(context: Context): String {
    return try {
        val pm = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = info.signingInfo
            if (signingInfo == null) emptyArray()
            else if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
            else signingInfo.signingCertificateHistory
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures ?: emptyArray()
        }
        val certBytes = signatures.firstOrNull()?.toByteArray() ?: return "unknown"
        val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
        digest.joinToString(":") { "%02X".format(it) }
    } catch (_: Exception) {
        "unknown"
    }
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    useOneTapOptionOnly: Boolean = false,
    onStatusChange: (String) -> Unit = {},
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: (String?) -> Unit = {}
): Job? {
    val clientId = resolveWebClientId(context)
    if (clientId == null) {
        onAuthError("Usanidi wa Google Sign-In haupatikani (ongeza GOOGLE_SERVICES_JSON kwenye GitHub Secrets).")
        return null
    }
    val activity = context.findActivity()
    if (activity == null) {
        onAuthError("Activity context haipatikani kwa kuingia.")
        return null
    }

    return scope.launch {
        try {
            onStatusChange("Inafungua akaunti za Google...")
            val result = withTimeout(30_000L) {
                if (useOneTapOptionOnly) {
                    val googleIdOption = GetGoogleIdOption.Builder()
                        .setFilterByAuthorizedAccounts(false)
                        .setServerClientId(clientId)
                        .setAutoSelectEnabled(false)
                        .build()
                    val request = GetCredentialRequest.Builder()
                        .addCredentialOption(googleIdOption)
                        .build()
                    credentialManager.getCredential(activity, request)
                } else {
                    try {
                        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
                        val primaryRequest = GetCredentialRequest.Builder()
                            .addCredentialOption(signInOption)
                            .build()
                        credentialManager.getCredential(activity, primaryRequest)
                    } catch (primaryEx: GetCredentialException) {
                        if (primaryEx is GetCredentialCancellationException) throw primaryEx
                        Log.w("Auth", "Primary Google Sign-In failed (${primaryEx.type}), trying fallback", primaryEx)
                        val fallbackOption = GetGoogleIdOption.Builder()
                            .setFilterByAuthorizedAccounts(false)
                            .setServerClientId(clientId)
                            .setAutoSelectEnabled(false)
                            .build()
                        val fallbackRequest = GetCredentialRequest.Builder()
                            .addCredentialOption(fallbackOption)
                            .build()
                        credentialManager.getCredential(activity, fallbackRequest)
                    }
                }
            }
            val cred = result.credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                onStatusChange("Inathibitisha akaunti na Firebase...")
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                withTimeout(20_000L) {
                    Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                }
                onAuthSuccess()
            } else {
                onAuthError("Aina ya kitambulisho haikubaliki (${cred.type}).")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In cancelled: ${e.errorMessage}", e)
            val detail = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
            onAuthCancelled(
                if (detail != null) {
                    "Uteuzi wa akaunti umesimama: $detail"
                } else {
                    "Uteuzi wa akaunti umekatizwa. Hakikisha hakuna app inayoelea juu ya skrini au jaribu Njia Mbadala hapa chini."
                }
            )
        } catch (_: CancellationException) {
            onAuthCancelled(null)
        } catch (e: NoCredentialException) {
            Log.e("Auth", "No Google credential found on device", e)
            val sha1 = getRuntimeSha1(activity)
            onAuthError("Akaunti ya Google haikupatikana au Google Play Services imekataa ombi. (SHA-1: $sha1)")
        } catch (e: GetCredentialException) {
            Log.e("Auth", "Credential error: ${e.type} - ${e.errorMessage}", e)
            val sha1 = getRuntimeSha1(activity)
            onAuthError("Hitilafu ya Google Sign-In: ${e.errorMessage ?: e.type} (SHA-1: $sha1)")
        } catch (e: FirebaseAuthException) {
            Log.e("Auth", "FirebaseAuth error: ${e.errorCode}", e)
            onAuthError("Hitilafu ya Firebase (${e.errorCode}): ${e.localizedMessage ?: "Jaribu tena."}")
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Imeshindikana kuingia kwa Google. Angalia mtandao kisha ujaribu tena.")
        }
    }
}

fun signOutUser(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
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
