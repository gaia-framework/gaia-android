package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class Assistant(
    val id: String,
    val name: String,
    val description: String?,
    val model: String?,
    val instructions: String?,
    val tools: List<String>? = null,
    val delegationEnabled: Boolean = false,
    val voiceDelegationMode: String? = null,
    val agentTeam: TeamChoice? = null,
)

data class NewAssistant(
    val name: String,
    val description: String,
    val model: String,
    val instructions: String,
    val tools: List<String>,
    val delegationEnabled: Boolean = false,
    val voiceDelegationMode: String? = null,
    val agentTeam: TeamChoice? = null,
)

data class Prompt(
    val id: String,
    val name: String,
    val description: String?,
    val template: String?,
    val variables: List<String>,
)

data class MediaPage(
    val items: List<MediaItem>,
    val nextCursor: String? = null,
)

data class MediaItem(
    val id: String,
    val name: String,
    val type: String,
    val previewUrl: String?,
    val createdAt: String?,
    val format: String? = null,
    val status: String,
    val durationSeconds: Double? = null,
    val width: Int? = null,
    val height: Int? = null,
    val fileSize: Long? = null,
    val origin: String? = null,
    val prompt: String? = null,
    val generationModel: String? = null,
    val mimeType: String? = null,
    val urlExpiresAt: String? = null,
    val music: Boolean = false,
    val songText: String? = null,
    val songTitle: String? = null,
    val editable: Boolean = false,
)

data class MediaExport(
    val contentUri: String,
    val fileName: String,
    val mimeType: String,
)

data class NotificationItem(
    val id: String,
    val title: String,
    val preview: String,
    val body: String?,
    val read: Boolean,
    val archived: Boolean,
    val priority: String,
    val createdAt: String?,
    val href: String?,
)

data class NotificationChannelPreference(
    val toast: Boolean,
    val push: Boolean,
)

data class NotificationPreferences(
    val categories: Map<String, NotificationChannelPreference>,
) {
    fun channel(category: String): NotificationChannelPreference =
        categories[category] ?: NotificationChannelPreference(toast = category == WORKFLOWS, push = false)

    companion object {
        const val WORKFLOWS = "workflows"
    }
}

data class IntegrationAccount(
    val id: String,
    val provider: String,
    val displayName: String,
    val connected: Boolean,
    val primary: Boolean,
    val scopes: List<String>,
    val username: String? = null,
    val authType: String? = null,
    val reconnectRequired: Boolean = false,
    val accountType: String? = null,
    val providerAccountId: String? = null,
)

data class AvailableIntegration(
    val provider: String,
    val name: String,
    val description: String?,
    val enabled: Boolean,
    val supportsAppInstallFlow: Boolean,
    val capabilities: List<IntegrationCapability> = emptyList(),
)

data class GithubRepository(
    val id: String,
    val fullName: String,
)

data class GithubInstallation(
    val id: String,
    val accountLogin: String?,
    val accountType: String?,
    val permissions: List<String>,
)

data class ConnectedDevice(
    val id: String,
    val name: String,
    val status: String,
    val health: String?,
    val capabilities: List<String>,
    val lastSeenAt: String?,
    val platform: String? = null,
    val runtimeKind: String? = null,
    val transport: String? = null,
    val trusted: Boolean = false,
    val clientVersion: String? = null,
    val workingDirectory: String? = null,
    val supportedEvents: List<String> = emptyList(),
    val eventLabels: Map<String, String> = emptyMap(),
    val activeConnectionCount: Int = 0,
    val reconnectCount: Int = 0,
    val lastIssue: String? = null,
    val supportedActions: List<String> = emptyList(),
    val actionDescriptors: List<DeviceActionDescriptor> = emptyList(),
    val actionAvailability: List<DeviceActionAvailability> = emptyList(),
    val realtimeMediaSources: List<CameraSource> = emptyList(),
    val revokedAt: String? = null,
)

data class DeviceEnrollment(
    val id: String,
    val label: String,
    val status: String,
    val runtimeKind: String?,
    val expiresAt: String?,
    val createdAt: String?,
)

data class DeviceConnection(
    val id: String,
    val deviceId: String,
    val status: String,
    val runtimeKind: String?,
    val label: String?,
    val connectedAt: String?,
    val lastHeartbeatAt: String?,
    val workingDirectory: String?,
    val allowedRoots: List<String>,
)

data class DeviceAuditEntry(
    val id: String,
    val action: String,
    val status: String,
    val permissionCategory: String?,
    val target: String?,
    val requestedAt: String?,
    val completedAt: String?,
    val errorMessage: String?,
)

data class DeviceEvent(
    val id: String,
    val deviceId: String,
    val eventType: String,
    val severity: String?,
    val payloadSummary: String,
    val occurredAt: String?,
    val receivedAt: String?,
)

data class DeviceCommand(
    val id: String,
    val deviceId: String,
    val label: String,
    val action: String,
    val status: String,
    val runtimeKind: String?,
    val attemptCount: Int,
    val createdAt: String?,
    val completedAt: String?,
    val errorSummary: String?,
)

data class DeviceEventRule(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val deviceId: String?,
    val eventType: String,
    val condition: DeviceRuleCondition?,
    val cooldownSeconds: Int,
    val failureBackoffSeconds: Int,
    val hourlyAttemptLimit: Int,
    val effects: List<DeviceRuleEffect>,
    val lastTriggeredAt: String?,
    val attemptCount: Int,
    val failureCount: Int,
) {
    val conditionOperator: String? get() = condition?.operator
    val conditionPath: String? get() = condition?.path
    val conditionValue: String? get() = condition?.displayValue()
    val actionType: String get() = effects.firstOrNull()?.type ?: "notify"
    val delivery: String get() = effects.firstOrNull()?.delivery ?: "notification_only"
    val title: String? get() = effects.firstOrNull()?.title
    val message: String? get() = effects.firstOrNull()?.message
    val instructions: String? get() = effects.firstOrNull()?.instructions
}

data class DeviceRuleCondition(
    val operator: String,
    val path: String? = null,
    val value: JsonElement? = null,
    val timezone: String? = null,
    val start: String? = null,
    val end: String? = null,
    val original: JsonObject? = null,
) {
    fun displayValue(): String? = value?.displayValue() ?: start?.let { startValue -> end?.let { "$startValue–$it" } }
}

data class DeviceRuleEffectTarget(
    val kind: String,
    val deviceId: String? = null,
)

data class DeviceRuleEffect(
    val id: String? = null,
    val type: String,
    val enabled: Boolean = true,
    val required: Boolean = true,
    val delaySeconds: Int? = null,
    val label: String? = null,
    val delivery: String? = null,
    val title: String? = null,
    val message: String? = null,
    val instructions: String? = null,
    val notify: Boolean? = null,
    val notifyOnCompletion: Boolean? = null,
    val includeEventMedia: Boolean? = null,
    val target: DeviceRuleEffectTarget? = null,
    val action: String? = null,
    val payload: JsonElement? = null,
    val requiredPermission: String? = null,
    val timeoutMs: Int? = null,
    val operation: String? = null,
    val sourceId: String? = null,
    val profileId: String? = null,
    val maximumSeconds: Int? = null,
    val prompt: String? = null,
    val frameCount: Int? = null,
    val retainEvidence: Boolean? = null,
    val original: JsonObject? = null,
)

data class DeviceRuleDraft(
    val name: String,
    val enabled: Boolean,
    val deviceId: String?,
    val eventType: String,
    val condition: DeviceRuleCondition?,
    val cooldownSeconds: Int,
    val failureBackoffSeconds: Int,
    val hourlyAttemptLimit: Int,
    val effects: List<DeviceRuleEffect>,
)

private fun JsonElement.displayValue(): String = toString().removeSurrounding("\"")

data class RotatedDeviceCredential(
    val deviceId: String,
    val runtimeKind: String?,
    val keyPrefix: String?,
    val deviceKey: String,
)

data class MemoryEntry(
    val id: String,
    val content: String,
    val summary: String?,
    val updatedAt: String?,
    val projectId: String? = null,
)

data class MemoryPage(
    val items: List<MemoryEntry>,
    val total: Int,
    val nextCursor: String?,
)

data class AuthorizationSession(
    val id: String,
    val clientId: String,
    val clientLabel: String,
    val scopes: List<String>,
    val assuranceLevel: String,
    val current: Boolean,
    val lastUsedAt: String?,
    val expiresAt: String?,
    val authenticationProvider: String? = null,
    val authenticationAccountType: String? = null,
    val authenticationTenantId: String? = null,
    val createdAt: String? = null,
)

data class AccountIdentity(
    val id: String,
    val provider: String,
    val email: String?,
    val displayName: String?,
    val unlinkable: Boolean,
)

data class AccountAccessCapabilities(
    val emailEnabled: Boolean,
    val passkeyEnabled: Boolean,
    val microsoftEnabled: Boolean,
    val appleEnabled: Boolean,
    val googleEnabled: Boolean,
    val accountEmailChangeEnabled: Boolean,
    val googleServerClientId: String? = null,
)

data class AccountProfile(
    val id: String,
    val email: String,
    val displayName: String?,
    val identities: List<AccountIdentity>,
    val authenticators: List<AccountAuthenticator> = emptyList(),
    val role: String? = null,
)

data class AccountAuthenticator(
    val id: String,
    val type: String,
    val provider: String?,
    val nickname: String?,
    val authenticatorName: String?,
    val transports: List<String>,
    val backedUp: Boolean?,
    val createdAt: String?,
    val lastUsedAt: String?,
)

sealed interface IdentityLinkResult {
    val provider: String
    val expiresAt: String

    data class NativeCredential(
        override val provider: String,
        val linkToken: String,
        override val expiresAt: String,
    ) : IdentityLinkResult

    data class ProviderRedirect(
        override val provider: String,
        val authorizationUrl: String,
        override val expiresAt: String,
    ) : IdentityLinkResult

    data class HostedProvider(
        override val provider: String,
        val authorizationUrl: String,
        override val expiresAt: String,
    ) : IdentityLinkResult
}

class HostedPasskeyAction(
    val token: String,
    val browser: IdentityLinkResult.HostedProvider,
    val attemptId: Long,
)

class NativeIdentityLinkRequest(
    val linkToken: String,
    val serverClientId: String,
) {
    val provider: String = "google"

    override fun toString(): String = "NativeIdentityLinkRequest(provider=$provider)"
}

data class PasskeyChallenge(
    val challengeToken: String,
    val expiresAt: String,
    val requestJson: String,
)

enum class PasskeyStepUpAction(
    val wireName: String,
) {
    ACCOUNT_DELETION("account_deletion"),
    DUPLICATE_RESOLUTION("duplicate_resolution"),
    IDENTITY_LINKING("identity_linking"),
    ACCOUNT_EMAIL_CHANGE("account_email_change"),
    TOTP_DISABLE("totp_disable"),
    TOTP_RECOVERY_CODES_REGENERATION("totp_recovery_codes_regeneration"),
}

data class TotpStatus(
    val enabled: Boolean,
    val enrolled: Boolean,
    val backupCodesRemaining: Int,
)

data class TotpEnrollment(
    val challengeToken: String,
    val secret: String,
    val issuer: String,
    val accountName: String,
    val otpauthUri: String,
)

data class AccountEmailChange(
    val status: String,
    val email: String?,
    val expiresAt: String?,
    val resendAvailableAt: String?,
)

data class RealtimeProvider(
    val name: String,
    val enabled: Boolean,
    val defaultModel: String?,
    val models: List<RealtimeModel>,
    val defaultVoice: String?,
    val voices: List<RealtimeVoice>,
)

data class RealtimeModel(
    val id: String,
    val displayName: String,
)

data class RealtimeVoice(
    val id: String,
    val displayName: String,
    val type: String?,
    val tone: String?,
    val description: String?,
)

data class SpeechVoice(
    val id: String,
    val name: String,
    val provider: String,
    val description: String?,
    val language: String?,
)

data class SpeechClip(
    val id: String,
    val displayName: String,
    val voiceName: String,
    val provider: String,
    val textPreview: String,
    val createdAtEpochMillis: Long,
    val durationMillis: Long,
    val exportUri: String,
    val mimeType: String = "application/octet-stream",
    val fileName: String = "speech.bin",
)

data class SpeechModel(
    val id: String,
    val provider: String,
    val displayName: String,
    val supportsInstructions: Boolean = false,
)

data class AppSettings(
    val model: String = "openai/gpt-5.4",
    val voice: String = "",
    val instructions: String = "",
    val realtimeProvider: String = "openai",
    val realtimeModel: String = "",
    val realtimeVoice: String = "",
    val showReasoning: Boolean = true,
    val showIntermediateMessages: Boolean = true,
    val showToolInvocations: Boolean = true,
    val pushNotificationsEnabled: Boolean = true,
    val selectedToolFunctions: List<String> = emptyList(),
    val reasoningEffortsByModel: Map<String, String> = emptyMap(),
    val showRunStatusAndDuration: Boolean = true,
    val providerStreamingEnabled: Boolean = true,
    val interactiveMode: InteractiveMode = InteractiveMode.Off,
)

enum class SystemAvailability {
    READY,
    NOT_READY,
    REACHABLE,
    UNVERIFIED,
}

data class SystemStatus(
    val availability: SystemAvailability,
    val httpStatus: Int,
    val version: String?,
    val latencyMillis: Long,
    val checkedAtEpochMillis: Long,
)

data class UserEventCursor(
    val conversation: Long? = null,
    val notification: Long? = null,
)

data class UserEvent(
    val family: String,
    val type: String,
    val sequence: Long,
    val payload: JsonObject,
    val replayed: Boolean,
)

val UserEvent.deletedConversationId: String?
    get() {
        if (family != "conversation" || type != "conversation.deleted") return null
        val id = payload["conversationId"] as? JsonPrimitive ?: return null
        return id.content.takeIf { id.isString && it.isNotBlank() }
    }

data class LearnedMemoryPage(
    val memories: List<LearnedMemory>,
    val nextCursor: String?,
)

data class LearnedMemory(
    val id: String,
    val kind: String,
    val state: String,
    val quote: String,
    val verification: String,
    val conversationId: String,
    val messageId: String,
    val projectId: String?,
    val observedAt: Long,
    val pinned: Boolean,
    val basis: String,
    val supersededAt: Long?,
    val actionSummary: String,
    val supportingEvidence: List<MemoryEvidence> = emptyList(),
)

data class MemoryEvidence(
    val role: String,
    val quote: String,
    val conversationId: String,
    val messageId: String,
    val observedAt: Long?,
)

data class MemoryLearningPreference(
    val enabled: Boolean,
    val available: Boolean,
)

data class ConversationRecallPreference(
    val enabled: Boolean,
    val available: Boolean,
)
