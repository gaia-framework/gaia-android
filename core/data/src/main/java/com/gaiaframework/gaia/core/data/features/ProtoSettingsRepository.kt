package com.gaiaframework.gaia.core.data.features

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.data.store.GaiaStateSerializer
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProtoSettingsRepository
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val sessions: SessionManager,
        private val environment: EnvironmentConfiguration,
    ) : SettingsRepository {
        private val dataStore: DataStore<GaiaState> =
            DataStoreFactory.create(
                serializer = GaiaStateSerializer,
                produceFile = { context.dataStoreFile("gaia_preferences.pb") },
            )

        // Preferences otherwise outlive sign-out and profile changes. Never transfer opt-in to a different session.
        private fun scope(state: AuthSessionState): String {
            val id = (state as? AuthSessionState.SignedIn)?.authorizationSessionId?.takeIf(String::isNotBlank) ?: return ""
            val material = environment.apiBaseUrl + "\u0000" + id
            return MessageDigest.getInstance("SHA-256").digest(material.toByteArray()).joinToString("") { "%02x".format(it) }
        }

        override val settings: Flow<AppSettings> =
            dataStore.data.combine(sessions.state) { preferences, session -> preferences.toAppSettings(scope(session)) }

        override suspend fun update(settings: AppSettings) {
            dataStore.updateData { current ->
                current.withSettings(settings, scope(sessions.state.value))
            }
        }
    }
