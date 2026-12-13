package com.gaiaframework.gaia.core.data.companion

import android.content.Context
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.companion.CompanionService
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.CompanionPreferences
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.AccountApi
import com.gaiaframework.gaia.core.network.CompanionApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest
import javax.inject.Inject

/** One instance per signed-in shell. Scope preferences to both server and account. */
class NetworkCompanionService
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val configuration: EnvironmentConfiguration,
        private val account: AccountApi,
        private val session: SessionManager,
        private val api: CompanionApi,
    ) : CompanionService {
        private val generation = signedInGeneration()
        private val store by lazy { context.getSharedPreferences("companion", Context.MODE_PRIVATE) }
        private lateinit var key: String

        override suspend fun load(): CompanionPreferences =
            withContext(Dispatchers.IO) {
                checkCurrent()
                val owner = account.profile().id
                require(owner.isNotBlank())
                checkCurrent()
                val identity = listOf(configuration.confirmedIssuer.orEmpty(), configuration.apiBaseUrl, owner).joinToString("\u0000")
                key = MessageDigest.getInstance("SHA-256").digest(identity.encodeToByteArray()).joinToString("") { "%02x".format(it) }
                store.getString(key, null)?.let { Json.decodeFromString<CompanionPreferences>(it) } ?: CompanionPreferences()
            }

        override fun save(preferences: CompanionPreferences) {
            if (::key.isInitialized && generation == signedInGeneration()) {
                store.edit().putString(key, Json.encodeToString(preferences)).apply()
            }
        }

        override suspend fun decide(
            voice: Boolean,
            id: String,
            request: JsonObject,
        ): JsonObject {
            checkCurrent()
            val direction = if (voice) api.voice(id, request) else api.chat(id, request)
            checkCurrent()
            return direction
        }

        private fun checkCurrent() = check(generation != null && generation == signedInGeneration())

        private fun signedInGeneration() = (session.state.value as? AuthSessionState.SignedIn)?.sessionGeneration
    }
