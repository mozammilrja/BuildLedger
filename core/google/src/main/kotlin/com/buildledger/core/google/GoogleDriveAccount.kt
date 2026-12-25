package com.buildledger.core.google

import android.accounts.Account
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.buildledger.core.backup.CloudAccount
import com.buildledger.core.cloud.AccessTokens
import com.buildledger.core.cloud.CloudException
import com.buildledger.core.cloud.CloudProblem
import com.buildledger.core.cloud.CloudStore
import com.buildledger.core.cloud.DriveStore
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Sign-in with Android's Credential Manager, then a separate permission for one thing: the hidden folder Drive keeps for this app (`drive.appdata`).
 * Access tokens come from Google Play services when needed and are never stored. [clientId] is the project's public web client id, not a secret.
 */
class GoogleDriveAccount(private val context: Context, private val prefs: UserPreferencesRepository, private val clientId: String) : CloudAccount {
    override val service = "Google Drive"
    override val unavailable: String? get() = if (clientId.isBlank()) "This build has no Google client id, so sign-in can't work yet." else null

    override suspend fun connect(activity: Activity, ask: suspend (IntentSender) -> Intent?): Result<String> = try {
        unavailable?.let { throw CloudException(CloudProblem.OTHER, it) }
        val option = GetSignInWithGoogleOption.Builder(clientId).setNonce(UUID.randomUUID().toString()).build()
        val credential = CredentialManager.create(activity).getCredential(activity, GetCredentialRequest.Builder().addCredentialOption(option).build()).credential
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) throw CloudException(CloudProblem.OTHER, "Google didn't return an account")
        val email = GoogleIdTokenCredential.createFrom(credential.data).id
        val client = Identity.getAuthorizationClient(activity)
        var result = client.authorize(request(email)).await()
        if (result.hasResolution()) {
            val answer = ask(checkNotNull(result.pendingIntent).intentSender) ?: throw CloudException(CloudProblem.SIGN_IN_NEEDED, "Permission for the backup folder wasn't given")
            result = client.getAuthorizationResultFromIntent(answer)
        }
        // The owner can agree to signing in and still refuse the folder.
        if (!granted(result)) throw CloudException(CloudProblem.SIGN_IN_NEEDED, "Permission for the backup folder wasn't given")
        prefs.setCloudAccount(email)
        Result.success(email)
    } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(CloudException((e as? CloudException)?.problem ?: CloudProblem.OTHER, explain(e), e)) }

    override suspend fun disconnect() {
        prefs.setCloudAccount("")
        // Best effort: signed out here is what counts.
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }

    override fun store(): CloudStore = DriveStore(object : AccessTokens {
        override suspend fun token(): String {
            val email = prefs.current().cloudAccount.ifEmpty { throw CloudException(CloudProblem.SIGN_IN_NEEDED, "You are signed out") }
            val r = try { Identity.getAuthorizationClient(context).authorize(request(email)).await() } catch (e: ApiException) {
                throw if (e.statusCode == CommonStatusCodes.NETWORK_ERROR || e.statusCode == CommonStatusCodes.TIMEOUT) CloudException(CloudProblem.OFFLINE, "No connection to Google", e) else CloudException(CloudProblem.SIGN_IN_NEEDED, "Google asks you to sign in again", e)
            }
            return r.accessToken?.takeIf { granted(r) && !r.hasResolution() } ?: throw CloudException(CloudProblem.SIGN_IN_NEEDED, "Google asks you to sign in again")
        }
        override suspend fun rejected(token: String) { runCatching { Identity.getAuthorizationClient(context).clearToken(ClearTokenRequest.builder().setToken(token).build()).await() } }
    })

    private fun request(email: String) = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).setAccount(Account(email, "com.google")).build()
    private fun granted(r: AuthorizationResult) = SCOPE in r.grantedScopes
    private fun explain(e: Exception): String = when (e) {
        is CloudException -> e.message.orEmpty()
        is GetCredentialCancellationException -> "Sign-in was cancelled"
        is NoCredentialException -> "There is no Google account on this phone. Add one in Android's settings."
        is GetCredentialException -> "Google sign-in didn't work: ${e.message ?: e.type}"
        is ApiException -> "Google didn't give access (${e.statusCode})"
        else -> "Sign-in didn't work: ${e.message ?: e.javaClass.simpleName}"
    }
    private companion object { const val SCOPE = "https://www.googleapis.com/auth/drive.appdata" }
}
