package com.gaiaframework.gaia.core.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.domain.features.UserEventCursorStore
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.UserEventCursor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProtoUserEventCursorStore @Inject constructor(
    @ApplicationContext context: Context,
    configuration: EnvironmentConfiguration,
) : UserEventCursorStore {
    private val dataStore: DataStore<GaiaState> =
        DataStoreFactory.create(
            serializer = GaiaStateSerializer,
            produceFile = {
                val filename = configuration.serverGeneration?.let { "gaia_user_events_$it.pb" } ?: "gaia_user_events.pb"
                context.dataStoreFile(filename)
            },
        )

    override suspend fun read(): UserEventCursor {
        val state = dataStore.data.first()
        return UserEventCursor(
            conversation = state.conversationEventCursor.takeIf { it > 0 },
            notification = state.notificationEventCursor.takeIf { it > 0 },
        )
    }

    override suspend fun update(cursor: UserEventCursor) {
        dataStore.updateData { current ->
            current.toBuilder()
                .setConversationEventCursor(cursor.conversation ?: 0)
                .setNotificationEventCursor(cursor.notification ?: 0)
                .setSchemaVersion(SCHEMA_VERSION)
                .build()
        }
    }

    private companion object {
        const val SCHEMA_VERSION = 2
    }
}
