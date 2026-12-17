package dev.similin.finlog.ui.backup

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import dev.similin.finlog.data.backup.GoogleDriveApis
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

@Composable
actual fun rememberDriveAuthorizer(): DriveAuthorizer {
    val context = LocalContext.current
    val client = remember(context) { Identity.getAuthorizationClient(context) }
    // The consent screen answers through the launcher; the waiting authorize call picks it up here
    val pending = remember { arrayOfNulls<CompletableDeferred<DriveAccess>>(1) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val waiting = pending[0].also { pending[0] = null } ?: return@rememberLauncherForActivityResult
        // A failed sign-in also ends as "cancelled", with the real reason inside the intent
        val data = result.data
        val access = if (data == null) {
            DriveAccess.Cancelled
        } else {
            try {
                client.getAuthorizationResultFromIntent(data).accessToken?.let { DriveAccess.Granted(it) }
                    ?: DriveAccess.Unavailable("Google didn't grant access to Drive.")
            } catch (error: ApiException) {
                if (error.statusCode == CommonStatusCodes.CANCELED && !error.isUnregisteredApp) DriveAccess.Cancelled
                else DriveAccess.Unavailable(explain(error), error.statusCode, error)
            }
        }
        waiting.complete(access)
    }

    return remember(client) {
        object : DriveAuthorizer {
            override val isSupported = true

            override suspend fun authorize(interactive: Boolean): DriveAccess {
                val request = AuthorizationRequest.builder()
                    .setRequestedScopes(listOf(Scope(GoogleDriveApis.SCOPE)))
                    .build()
                val result = try {
                    requestAccess(request)
                } catch (error: ApiException) {
                    return DriveAccess.Unavailable(explain(error), error.statusCode, error)
                }
                val consent = result.pendingIntent
                if (result.hasResolution() && consent != null) {
                    if (!interactive) return DriveAccess.NeedsConsent
                    val waiting = CompletableDeferred<DriveAccess>()
                    pending[0] = waiting
                    launcher.launch(IntentSenderRequest.Builder(consent.intentSender).build())
                    return waiting.await()
                }
                return result.accessToken?.let { DriveAccess.Granted(it) }
                    ?: DriveAccess.Unavailable("Google didn't grant access to Drive.")
            }

            private suspend fun requestAccess(request: AuthorizationRequest): AuthorizationResult =
                suspendCancellableCoroutine { continuation ->
                    client.authorize(request)
                        .addOnSuccessListener { continuation.resume(it) }
                        .addOnFailureListener { error ->
                            continuation.resumeWith(Result.failure(error as? ApiException ?: ApiException(
                                com.google.android.gms.common.api.Status(CommonStatusCodes.INTERNAL_ERROR, error.message)
                            )))
                        }
                }
        }
    }
}

/**
 * The usual first-run problem: no Android OAuth client for this package and signing
 * key. Google reports it as code 10, or under a generic code with the reason in the text.
 */
private val ApiException.isUnregisteredApp: Boolean
    get() = statusCode == CommonStatusCodes.DEVELOPER_ERROR ||
        listOf("UNREGISTERED_ON_API_CONSOLE", "[28444]").any { it in message.orEmpty() }

private fun explain(error: ApiException): String {
    Log.w("DriveAuthorizer", "Google sign-in failed", error)
    return when {
        error.isUnregisteredApp ->
            "FinLog isn't registered with Google yet. Add an Android OAuth client in Google Cloud."
        error.statusCode == CommonStatusCodes.NETWORK_ERROR -> "No connection to Google. Try again when you're online."
        error.statusCode == CommonStatusCodes.INTERNAL_ERROR ->
            "Google sign-in failed (code 8). If it keeps happening, check FinLog's OAuth client in Google Cloud."
        else -> "Google sign-in failed (code ${error.statusCode})."
    }
}
