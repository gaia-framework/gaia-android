package com.gaiaframework.gaia.feature.chats

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

internal fun syntheticMailApprovalPayload(): JsonElement =
    Json.parseToJsonElement(
        """[{"toolName":"gmail_send","providerCallId":"mail-call","summary":"Send the synthetic email","requestedPayloadPreview":{
    "providerAccountId":"synthetic-account","senderAccount":{"providerAccountId":"synthetic-account","email":"sender@example.test"},
    "to":["recipient@example.test"],"cc":[],"bcc":[],"subject":"Synthetic approval","body":"Synthetic message.",
    "attachments":[],"digest":"${"a".repeat(64)}"}}]""",
    )
