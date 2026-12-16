package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.UserEventCursor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

internal sealed interface UserEventProtocolMessage {
    data object Connected : UserEventProtocolMessage

    data class Event(
        val value: UserEvent,
    ) : UserEventProtocolMessage

    data class Replay(
        val cursor: UserEventCursor,
    ) : UserEventProtocolMessage
}

internal data class PresenceSnapshot(
    val deviceId: String,
    val sessionId: String,
    val appState: String,
    val activeConversationId: String?,
    val lastInteractionAt: String?,
    val sequence: Long,
)

internal class UserEventProtocol(
    private val json: Json,
) {
    fun decode(text: String): UserEventProtocolMessage? {
        val envelope = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        return when (envelope.string("type")) {
            "session.connected" -> UserEventProtocolMessage.Connected
            "user_events.event" -> decodeEvent(envelope.objectValue("payload"))
            "user_events.replay" -> decodeReplay(envelope.objectValue("payload"))
            else -> null
        }
    }

    fun subscribe(
        cursor: UserEventCursor,
        insight: Long = 0L,
    ): String =
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("user_events.subscribe"),
                "payload" to
                    JsonObject(
                        mapOf(
                            "afterSequence" to JsonNull,
                            "cursors" to
                                JsonObject(
                                    mapOf(
                                        // An explicit null rejects the whole subscription on a fresh install.
                                        "conversation" to JsonPrimitive(cursor.conversation ?: 0L),
                                        "notification" to JsonPrimitive(cursor.notification ?: 0L),
                                        "insight" to JsonPrimitive(insight),
                                    ),
                                ),
                        ),
                    ),
            ),
        ).toString()

    fun presence(
        type: String,
        snapshot: PresenceSnapshot,
    ): String =
        JsonObject(
            mapOf(
                "type" to JsonPrimitive(type),
                "payload" to presencePayload(snapshot),
            ),
        ).toString()

    private fun decodeEvent(payload: JsonObject?): UserEventProtocolMessage.Event? {
        val eventObject = payload?.objectValue("event") ?: return null
        val family = eventObject.string("family") ?: return null
        val sequence = eventObject.long("sequence") ?: return null
        return UserEventProtocolMessage.Event(
            UserEvent(
                family = family,
                type = eventObject.string("type", "name").orEmpty(),
                sequence = sequence,
                payload = eventObject.objectValue("payload") ?: JsonObject(emptyMap()),
                replayed = payload.boolean("replayed") == true,
            ),
        )
    }

    private fun decodeReplay(payload: JsonObject?): UserEventProtocolMessage.Replay? {
        val cursors = payload?.objectValue("cursors") ?: return null
        return UserEventProtocolMessage.Replay(
            UserEventCursor(
                conversation = cursors.long("conversation"),
                notification = cursors.long("notification"),
            ),
        )
    }

    private fun presencePayload(snapshot: PresenceSnapshot): JsonObject =
        JsonObject(
            mapOf(
                "deviceId" to JsonPrimitive(snapshot.deviceId),
                "sessionId" to JsonPrimitive(snapshot.sessionId),
                "platform" to JsonPrimitive("android"),
                "clientClass" to JsonPrimitive("mobile"),
                "appState" to JsonPrimitive(snapshot.appState),
                "activeConversationId" to snapshot.activeConversationId?.let(::JsonPrimitive).orNull(),
                "visibilityState" to
                    JsonPrimitive(if (snapshot.appState == "background") "hidden" else "visible"),
                "hasFocus" to JsonPrimitive(snapshot.appState == "foreground"),
                "lastInteractionAt" to JsonPrimitive(snapshot.lastInteractionAt),
                "seq" to JsonPrimitive(snapshot.sequence),
            ),
        )

    private fun JsonObject.string(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> get(key)?.jsonPrimitive?.contentOrNull }

    private fun JsonObject.long(key: String): Long? = get(key)?.jsonPrimitive?.longOrNull

    private fun JsonObject.boolean(key: String): Boolean? = get(key)?.jsonPrimitive?.booleanOrNull

    private fun JsonObject.objectValue(key: String): JsonObject? = get(key) as? JsonObject

    private fun JsonElement?.orNull(): JsonElement = this ?: JsonNull
}
