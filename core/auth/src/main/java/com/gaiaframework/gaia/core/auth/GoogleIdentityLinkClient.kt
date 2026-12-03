package com.gaiaframework.gaia.core.auth

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.CancellationException

class GoogleIdentityLinkClient(
    context: Context,
) {
    private val credentialManager = CredentialManager.create(context.applicationContext)

    suspend fun acquireIdToken(
        activity: Activity,
        serverClientId: String,
        nonce: String? = null,
    ): String {
        require(serverClientId.isNotBlank()) { "Google identity linking is not configured." }
        return try {
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
            val option = GetSignInWithGoogleOption.Builder(serverClientId).apply { nonce?.let { setNonce(it) } }.build()
            val result =
                credentialManager.getCredential(
                    context = activity,
                    request = GetCredentialRequest.Builder().addCredentialOption(option).build(),
                )
            result.credential.googleIdToken()
        } catch (error: GetCredentialException) {
            error.raiseAsGoogleIdentityLinkException()
        } catch (error: ClearCredentialException) {
            raiseGoogleIdentityLinkException("Google account linking is temporarily unavailable.", error)
        } catch (error: GoogleIdTokenParsingException) {
            raiseGoogleIdentityLinkException("Google returned an invalid identity credential.", error)
        }
    }

    suspend fun clearCredentialStateBestEffort() {
        try {
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        } catch (error: CancellationException) {
            throw error
        } catch (_: ClearCredentialException) {
            // The provider token has already been consumed; cleanup is best effort.
        }
    }
}

private fun androidx.credentials.Credential.googleIdToken(): String {
    val credential =
        this as? CustomCredential
            ?: throw GoogleIdentityLinkException("Google did not return an identity credential.")
    if (credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        throw GoogleIdentityLinkException("Google returned an unsupported credential type.")
    }
    return GoogleIdTokenCredential.createFrom(credential.data).idToken
}

private fun GetCredentialException.raiseAsGoogleIdentityLinkException(): Nothing =
    throw when (this) {
        is GetCredentialCancellationException -> GoogleIdentityLinkException("Google account linking was cancelled.", this)
        else -> GoogleIdentityLinkException("Google account linking is temporarily unavailable.", this)
    }

private fun raiseGoogleIdentityLinkException(
    message: String,
    cause: Throwable,
): Nothing = throw GoogleIdentityLinkException(message, cause)

class GoogleIdentityLinkException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
