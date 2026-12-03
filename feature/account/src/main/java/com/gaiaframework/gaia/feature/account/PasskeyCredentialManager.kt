package com.gaiaframework.gaia.feature.account

import android.content.Context
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential

class PasskeyCredentialManager {
    suspend fun createPasskey(context: Context, requestJson: String): String {
        require(requestJson.isNotBlank()) { "GAIA returned empty passkey creation options." }
        val response =
            CredentialManager.create(context).createCredential(
                context = context,
                request = CreatePublicKeyCredentialRequest(requestJson = requestJson),
            )
        return (response as? CreatePublicKeyCredentialResponse)?.registrationResponseJson
            ?: error("Android did not return a public-key credential response.")
    }

    suspend fun verifyPasskey(context: Context, requestJson: String): String {
        require(requestJson.isNotBlank()) { "GAIA returned empty passkey verification options." }
        val response =
            CredentialManager.create(context).getCredential(
                context = context,
                request =
                    GetCredentialRequest(
                        credentialOptions = listOf(GetPublicKeyCredentialOption(requestJson = requestJson)),
                    ),
            )
        return (response.credential as? PublicKeyCredential)?.authenticationResponseJson
            ?: error("Android did not return a passkey assertion response.")
    }
}
