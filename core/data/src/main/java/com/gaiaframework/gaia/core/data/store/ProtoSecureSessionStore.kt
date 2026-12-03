package com.gaiaframework.gaia.core.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.data.security.AndroidKeystoreCipher
import com.gaiaframework.gaia.core.data.security.EncryptedValue
import com.gaiaframework.gaia.core.domain.auth.SecureSessionStore
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.StoredRefreshCredential
import com.gaiaframework.gaia.core.model.StoredPendingAuthorization
import com.google.protobuf.ByteString
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProtoSecureSessionStore @Inject constructor(
    @ApplicationContext context: Context,
    private val cipher: AndroidKeystoreCipher,
    configuration: EnvironmentConfiguration,
) : SecureSessionStore {
    private val json = Json { ignoreUnknownKeys = false }
    private val dataStore: DataStore<GaiaState> =
        DataStoreFactory.create(
            serializer = GaiaStateSerializer,
            produceFile = { context.dataStoreFile(configuration.serverGeneration?.let { "gaia_state_$it.pb" } ?: "gaia_state.pb") },
        )

    override suspend fun readRefreshCredential(): StoredRefreshCredential? {
        val state = dataStore.data.first()
        if (state.refreshTokenCiphertext.isEmpty || state.refreshTokenIv.isEmpty) return null
        val plaintext =
            runCatching {
                cipher.decrypt(
                    EncryptedValue(
                        state.refreshTokenCiphertext.toByteArray(),
                        state.refreshTokenIv.toByteArray(),
                    ),
                )
            }.getOrElse {
                clearRefreshCredential()
                return null
            }
        return StoredRefreshCredential(
            refreshToken = plaintext.toString(Charsets.UTF_8),
            absoluteExpiresAtEpochSeconds = state.refreshTokenAbsoluteExpiryEpochSeconds,
        )
    }

    override suspend fun writeRefreshCredential(credential: StoredRefreshCredential) {
        val encrypted = cipher.encrypt(credential.refreshToken.toByteArray(Charsets.UTF_8))
        dataStore.updateData { current ->
            current.toBuilder()
                .setRefreshTokenCiphertext(ByteString.copyFrom(encrypted.ciphertext))
                .setRefreshTokenIv(ByteString.copyFrom(encrypted.iv))
                .setRefreshTokenAbsoluteExpiryEpochSeconds(credential.absoluteExpiresAtEpochSeconds)
                .setSchemaVersion(SCHEMA_VERSION)
                .build()
        }
    }

    override suspend fun clearRefreshCredential() {
        dataStore.updateData { current ->
            current.toBuilder()
                .clearRefreshTokenCiphertext()
                .clearRefreshTokenIv()
                .clearRefreshTokenAbsoluteExpiryEpochSeconds()
                .build()
        }
    }

    override suspend fun readPendingAuthorization(): StoredPendingAuthorization? {
        val state = dataStore.data.first()
        if (state.pendingAuthorizationCiphertext.isEmpty || state.pendingAuthorizationIv.isEmpty) return null
        return runCatching {
            val plaintext =
                cipher.decrypt(
                    EncryptedValue(
                        state.pendingAuthorizationCiphertext.toByteArray(),
                        state.pendingAuthorizationIv.toByteArray(),
                    ),
                    PENDING_AUTHORIZATION_AAD,
                )
            json.decodeFromString<PendingAuthorizationEnvelope>(plaintext.toString(Charsets.UTF_8)).toModel()
        }.getOrElse {
            clearPendingAuthorization()
            null
        }
    }

    override suspend fun writePendingAuthorization(authorization: StoredPendingAuthorization) {
        val plaintext = json.encodeToString(PendingAuthorizationEnvelope.from(authorization)).toByteArray(Charsets.UTF_8)
        val encrypted = cipher.encrypt(plaintext, PENDING_AUTHORIZATION_AAD)
        dataStore.updateData { current ->
            current.toBuilder()
                .setPendingAuthorizationCiphertext(ByteString.copyFrom(encrypted.ciphertext))
                .setPendingAuthorizationIv(ByteString.copyFrom(encrypted.iv))
                .setSchemaVersion(SCHEMA_VERSION)
                .build()
        }
    }

    override suspend fun clearPendingAuthorization() {
        dataStore.updateData { current ->
            current.toBuilder()
                .clearPendingAuthorizationCiphertext()
                .clearPendingAuthorizationIv()
                .build()
        }
    }

    private companion object {
        const val SCHEMA_VERSION = 2
        val PENDING_AUTHORIZATION_AAD = "gaia.pending-authorization.v1".toByteArray(Charsets.US_ASCII)
    }
}

@Serializable
private data class PendingAuthorizationEnvelope(
    val state: String,
    val codeVerifier: String,
    val redirectUri: String,
    val createdAtEpochSeconds: Long,
    val expiresAtEpochSeconds: Long,
    val generation: Long,
) {
    fun toModel() =
        StoredPendingAuthorization(
            state = state,
            codeVerifier = codeVerifier,
            redirectUri = redirectUri,
            createdAtEpochSeconds = createdAtEpochSeconds,
            expiresAtEpochSeconds = expiresAtEpochSeconds,
            generation = generation,
        )

    companion object {
        fun from(value: StoredPendingAuthorization) =
            PendingAuthorizationEnvelope(
                state = value.state,
                codeVerifier = value.codeVerifier,
                redirectUri = value.redirectUri,
                createdAtEpochSeconds = value.createdAtEpochSeconds,
                expiresAtEpochSeconds = value.expiresAtEpochSeconds,
                generation = value.generation,
            )
    }
}
