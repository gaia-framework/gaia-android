package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.AccountAccessCapabilities
import com.gaiaframework.gaia.core.model.AccountAuthenticator
import com.gaiaframework.gaia.core.model.AccountEmailChange
import com.gaiaframework.gaia.core.model.AccountProfile
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.AuthorizationSession
import com.gaiaframework.gaia.core.model.AvailableIntegration
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.DeviceAuditEntry
import com.gaiaframework.gaia.core.model.DeviceCommand
import com.gaiaframework.gaia.core.model.DeviceConnection
import com.gaiaframework.gaia.core.model.DeviceEnrollment
import com.gaiaframework.gaia.core.model.DeviceEvent
import com.gaiaframework.gaia.core.model.DeviceEventRule
import com.gaiaframework.gaia.core.model.DeviceRuleDraft
import com.gaiaframework.gaia.core.model.GithubInstallation
import com.gaiaframework.gaia.core.model.IdentityLinkResult
import com.gaiaframework.gaia.core.model.IntegrationAccount
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.model.MemoryEntry
import com.gaiaframework.gaia.core.model.MemoryPage
import com.gaiaframework.gaia.core.model.NewAssistant
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.model.NotificationPreferences
import com.gaiaframework.gaia.core.model.PasskeyChallenge
import com.gaiaframework.gaia.core.model.PasskeyStepUpAction
import com.gaiaframework.gaia.core.model.Prompt
import com.gaiaframework.gaia.core.model.RealtimeProvider
import com.gaiaframework.gaia.core.model.RotatedDeviceCredential
import com.gaiaframework.gaia.core.model.SpeechClip
import com.gaiaframework.gaia.core.model.SpeechVoice
import com.gaiaframework.gaia.core.model.SystemStatus
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.model.TotpEnrollment
import com.gaiaframework.gaia.core.model.TotpStatus
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.UserEventCursor
import kotlinx.coroutines.flow.Flow

interface AssistantRepository {
    suspend fun assistants(): List<Assistant>

    suspend fun assistant(id: String): Assistant

    suspend fun create(request: NewAssistant): Assistant

    suspend fun updateTeam(
        id: String,
        choice: TeamChoice,
    ): Assistant = error("Team settings are unavailable.")

    suspend fun updateDelegation(
        id: String,
        enabled: Boolean,
    ): Assistant

    suspend fun delete(id: String)
}

interface PromptRepository {
    suspend fun prompts(): List<Prompt>

    suspend fun save(
        id: String?,
        name: String,
        description: String,
        template: String,
    ): Prompt

    suspend fun delete(id: String)
}

interface MediaRepository {
    suspend fun mediaPage(
        query: String? = null,
        type: String? = null,
        cursor: String? = null,
        oldestFirst: Boolean = false,
    ): MediaPage

    suspend fun removeFromLibrary(id: String)

    suspend fun media(id: String): MediaItem

    suspend fun delete(id: String)

    suspend fun export(id: String): MediaExport

    suspend fun clearPrivateState()
}

interface NotificationRepository {
    suspend fun notifications(archived: Boolean = false): List<NotificationItem>

    suspend fun setRead(
        id: String,
        read: Boolean,
    )

    suspend fun archive(id: String)

    suspend fun delete(id: String)

    suspend fun markAllRead()

    suspend fun preferences(): NotificationPreferences

    suspend fun updatePreferences(preferences: NotificationPreferences): NotificationPreferences
}

interface IntegrationRepository {
    suspend fun available(): List<AvailableIntegration>

    suspend fun accounts(): List<IntegrationAccount>

    suspend fun beginOAuth(
        provider: String,
        redirectUri: String,
        challenge: String,
    ): String

    suspend fun beginGithubInstall(
        redirectUri: String,
        challenge: String,
    ): String

    suspend fun beginGithubDiscovery(
        redirectUri: String,
        challenge: String,
    ): String

    suspend fun githubInstallations(linkedOnly: Boolean = false): List<GithubInstallation>

    suspend fun githubRepositories(installationId: String): List<com.gaiaframework.gaia.core.model.GithubRepository>

    suspend fun linkGithubInstallation(installation: GithubInstallation)

    suspend fun disconnect(
        provider: String,
        username: String? = null,
        authType: String? = null,
    )

    suspend fun setPrimary(
        provider: String,
        accountId: String,
    )
}

interface ConnectedDeviceRepository {
    suspend fun devices(): List<ConnectedDevice>

    suspend fun device(id: String): ConnectedDevice

    suspend fun enrollments(
        status: String? = null,
        limit: Int = 50,
        offset: Int = 0,
    ): List<DeviceEnrollment>

    suspend fun events(query: DeviceEventQuery = DeviceEventQuery()): List<DeviceEvent>

    suspend fun commands(query: DeviceCommandQuery = DeviceCommandQuery()): List<DeviceCommand>

    suspend fun eventRules(
        deviceId: String? = null,
        eventType: String? = null,
        enabled: Boolean? = null,
        limit: Int = 50,
        offset: Int = 0,
    ): List<DeviceEventRule>

    suspend fun saveEventRule(
        id: String?,
        draft: DeviceRuleDraft,
    ): DeviceEventRule

    suspend fun deleteEventRule(id: String)

    suspend fun revokeEnrollment(id: String): DeviceEnrollment

    suspend fun connections(id: String): List<DeviceConnection>

    suspend fun audit(id: String): List<DeviceAuditEntry>

    suspend fun disconnect(id: String)

    suspend fun rotateCredential(id: String): RotatedDeviceCredential

    suspend fun revoke(id: String)

    suspend fun delete(id: String)
}

interface MemoryRepository {
    suspend fun recallPreference(): com.gaiaframework.gaia.core.model.ConversationRecallPreference

    suspend fun setRecallPreference(enabled: Boolean): com.gaiaframework.gaia.core.model.ConversationRecallPreference

    suspend fun chatDefault(): Boolean

    suspend fun setChatDefault(fresh: Boolean): Boolean

    suspend fun organize(projectId: String?): Int

    suspend fun learningPreference(): com.gaiaframework.gaia.core.model.MemoryLearningPreference

    suspend fun setLearning(enabled: Boolean): com.gaiaframework.gaia.core.model.MemoryLearningPreference

    suspend fun learnedMemories(cursor: String? = null): com.gaiaframework.gaia.core.model.LearnedMemoryPage

    suspend fun changeLearned(
        id: String,
        content: String? = null,
        pinned: Boolean? = null,
        state: String? = null,
    )

    suspend fun forgetLearned(id: String)

    suspend fun memories(
        query: String? = null,
        cursor: String? = null,
    ): MemoryPage

    suspend fun update(
        id: String,
        content: String,
    ): MemoryEntry

    suspend fun delete(id: String)

    suspend fun clear()
}

interface AccountRepository {
    suspend fun startHostedPasskey(
        action: String,
        nickname: String?,
    ): com.gaiaframework.gaia.core.model.HostedPasskeyAction

    suspend fun capabilities(): AccountAccessCapabilities

    suspend fun profile(): AccountProfile

    suspend fun updateProfileName(name: String): AccountProfile

    suspend fun unlinkIdentity(
        id: String,
        passkeyVerificationToken: String? = null,
    )

    suspend fun renameAuthenticator(
        id: String,
        nickname: String?,
    ): AccountProfile

    suspend fun removeAuthenticator(id: String)

    suspend fun startPasskeyEnrollment(nickname: String?): PasskeyChallenge

    suspend fun completePasskeyEnrollment(
        challengeToken: String,
        responseJson: String,
    ): AccountAuthenticator

    suspend fun beginIdentityLink(
        provider: String,
        redirectUri: String,
        passkeyVerificationToken: String? = null,
    ): IdentityLinkResult

    suspend fun completeGoogleIdentityLink(
        linkToken: String,
        idToken: String,
    )
}

interface AuthorizationSessionRepository {
    suspend fun sessions(): List<AuthorizationSession>

    suspend fun revokeSession(id: String)

    suspend fun revokeOthers(): Int
}

interface AccountSecurityRepository {
    suspend fun startPasskeyStepUp(action: PasskeyStepUpAction): PasskeyChallenge

    suspend fun completePasskeyStepUp(
        action: PasskeyStepUpAction,
        challengeToken: String,
        responseJson: String,
    ): String

    suspend fun totpStatus(): TotpStatus

    suspend fun startTotpEnrollment(): TotpEnrollment

    suspend fun completeTotpEnrollment(
        challengeToken: String,
        code: String,
    ): List<String>

    suspend fun disableTotp(passkeyVerificationToken: String? = null)

    suspend fun regenerateRecoveryCodes(passkeyVerificationToken: String? = null): List<String>

    suspend fun addEmailSignIn(
        email: String,
        password: String,
    )

    suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
    )

    suspend fun accountEmailChange(): AccountEmailChange

    suspend fun requestAccountEmailChange(
        newEmail: String,
        currentPassword: String?,
        passkeyVerificationToken: String? = null,
    ): AccountEmailChange

    suspend fun resendAccountEmailChange(): AccountEmailChange

    suspend fun cancelAccountEmailChange()
}

fun interface RealtimeRepository {
    suspend fun providers(): List<RealtimeProvider>
}

interface SpeechRepository {
    val playbackActive: Flow<Boolean>

    suspend fun models(): List<com.gaiaframework.gaia.core.model.SpeechModel> = emptyList()

    suspend fun modelPreferences(): Map<String, String> = emptyMap()

    suspend fun selectModel(
        provider: String,
        model: String,
    ) = Unit

    /** Returns a share-ready URI with the original audio MIME type and filename; file stores may prepare a temporary copy. */
    suspend fun export(id: String): SpeechClip = clips().firstOrNull { it.id == id } ?: error("Speech clip not found.")

    suspend fun voices(): List<SpeechVoice>

    suspend fun clips(): List<SpeechClip>

    suspend fun synthesize(
        text: String,
        voiceName: String,
        provider: String,
        model: String?,
        instructions: String?,
    ): SpeechClip

    suspend fun speak(
        text: String,
        voiceName: String,
        provider: String,
        model: String?,
        instructions: String?,
    )

    suspend fun play(id: String)

    suspend fun stop()

    suspend fun rename(
        id: String,
        displayName: String,
    )

    suspend fun delete(id: String)

    suspend fun clear()
}

interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun update(settings: AppSettings)
}

fun interface SystemStatusRepository {
    suspend fun check(): SystemStatus
}

interface UserEventCursorStore {
    suspend fun read(): UserEventCursor

    suspend fun update(cursor: UserEventCursor)
}

interface UserEventRepository {
    val events: Flow<UserEvent>
    val connected: Flow<Boolean>
}
