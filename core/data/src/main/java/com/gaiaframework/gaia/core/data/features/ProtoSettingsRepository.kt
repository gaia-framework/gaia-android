package com.gaiaframework.gaia.core.data.features

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.data.store.GaiaStateSerializer
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.model.AppSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProtoSettingsRepository
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : SettingsRepository {
        private val dataStore: DataStore<GaiaState> =
            DataStoreFactory.create(
                serializer = GaiaStateSerializer,
                produceFile = { context.dataStoreFile("gaia_preferences.pb") },
            )

        override val settings: Flow<AppSettings> = dataStore.data.map { it.toAppSettings() }

        override suspend fun update(settings: AppSettings) {
            dataStore.updateData { current ->
                current.withSettings(settings)
            }
        }
    }
