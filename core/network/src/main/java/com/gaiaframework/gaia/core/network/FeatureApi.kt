package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.AccountAuthenticatorEnvelopeDto
import com.gaiaframework.gaia.core.network.dto.AccountEmailChangeDto
import com.gaiaframework.gaia.core.network.dto.AccountProfileDto
import com.gaiaframework.gaia.core.network.dto.AssistantDto
import com.gaiaframework.gaia.core.network.dto.AssistantEnvelopeDto
import com.gaiaframework.gaia.core.network.dto.AssistantListDto
import com.gaiaframework.gaia.core.network.dto.AuthCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.AuthorizationSessionListDto
import com.gaiaframework.gaia.core.network.dto.AvailableIntegrationListDto
import com.gaiaframework.gaia.core.network.dto.BeginIdentityLinkDto
import com.gaiaframework.gaia.core.network.dto.ChangePasswordDto
import com.gaiaframework.gaia.core.network.dto.ClearMemoriesDto
import com.gaiaframework.gaia.core.network.dto.CompletePasskeyEnrollmentDto
import com.gaiaframework.gaia.core.network.dto.CompletePasskeyStepUpDto
import com.gaiaframework.gaia.core.network.dto.CompleteTotpEnrollmentDto
import com.gaiaframework.gaia.core.network.dto.ConnectedDeviceDto
import com.gaiaframework.gaia.core.network.dto.ConnectedDeviceListDto
import com.gaiaframework.gaia.core.network.dto.CreateAssistantDto
import com.gaiaframework.gaia.core.network.dto.DeviceAuditListDto
import com.gaiaframework.gaia.core.network.dto.DeviceCommandListDto
import com.gaiaframework.gaia.core.network.dto.DeviceConnectionListDto
import com.gaiaframework.gaia.core.network.dto.DeviceEnrollmentEnvelopeDto
import com.gaiaframework.gaia.core.network.dto.DeviceEnrollmentListDto
import com.gaiaframework.gaia.core.network.dto.DeviceEventListDto
import com.gaiaframework.gaia.core.network.dto.DeviceEventRuleEnvelopeDto
import com.gaiaframework.gaia.core.network.dto.DeviceEventRuleListDto
import com.gaiaframework.gaia.core.network.dto.EmailSignInDto
import com.gaiaframework.gaia.core.network.dto.EmptyBodyDto
import com.gaiaframework.gaia.core.network.dto.GithubInstallationListDto
import com.gaiaframework.gaia.core.network.dto.GoogleNativeIdentityLinkDto
import com.gaiaframework.gaia.core.network.dto.IdentityLinkCompletionDto
import com.gaiaframework.gaia.core.network.dto.IdentityLinkResultDto
import com.gaiaframework.gaia.core.network.dto.IntegrationAccountListDto
import com.gaiaframework.gaia.core.network.dto.IntegrationTransactionDto
import com.gaiaframework.gaia.core.network.dto.IntegrationUrlDto
import com.gaiaframework.gaia.core.network.dto.LinkGithubInstallationDto
import com.gaiaframework.gaia.core.network.dto.MediaDto
import com.gaiaframework.gaia.core.network.dto.MediaListDto
import com.gaiaframework.gaia.core.network.dto.MemoryEnvelopeDto
import com.gaiaframework.gaia.core.network.dto.MemoryPageDto
import com.gaiaframework.gaia.core.network.dto.MessageDto
import com.gaiaframework.gaia.core.network.dto.ModelCatalogDto
import com.gaiaframework.gaia.core.network.dto.NativeIntegrationFlowDto
import com.gaiaframework.gaia.core.network.dto.NotificationListDto
import com.gaiaframework.gaia.core.network.dto.NotificationMutationDto
import com.gaiaframework.gaia.core.network.dto.NotificationPreferencesDto
import com.gaiaframework.gaia.core.network.dto.PasskeyChallengeDto
import com.gaiaframework.gaia.core.network.dto.PasskeyVerificationDto
import com.gaiaframework.gaia.core.network.dto.PromptEnvelopeDto
import com.gaiaframework.gaia.core.network.dto.PromptListDto
import com.gaiaframework.gaia.core.network.dto.PushEndpointDto
import com.gaiaframework.gaia.core.network.dto.RealtimeProviderListDto
import com.gaiaframework.gaia.core.network.dto.RecoveryCodesDto
import com.gaiaframework.gaia.core.network.dto.RegisterPushEndpointDto
import com.gaiaframework.gaia.core.network.dto.RenameAuthenticatorDto
import com.gaiaframework.gaia.core.network.dto.RequestAccountEmailChangeDto
import com.gaiaframework.gaia.core.network.dto.RevokedSessionsDto
import com.gaiaframework.gaia.core.network.dto.RotatedDeviceCredentialDto
import com.gaiaframework.gaia.core.network.dto.SaveDeviceEventRuleDto
import com.gaiaframework.gaia.core.network.dto.SavePromptDto
import com.gaiaframework.gaia.core.network.dto.SpeechPlatformListDto
import com.gaiaframework.gaia.core.network.dto.StartPasskeyEnrollmentDto
import com.gaiaframework.gaia.core.network.dto.StartPasskeyStepUpDto
import com.gaiaframework.gaia.core.network.dto.SynthesizeSpeechDto
import com.gaiaframework.gaia.core.network.dto.TotpEnrollmentDto
import com.gaiaframework.gaia.core.network.dto.TotpStatusDto
import com.gaiaframework.gaia.core.network.dto.UnregisterPushEndpointDto
import com.gaiaframework.gaia.core.network.dto.UpdateDelegationDto
import com.gaiaframework.gaia.core.network.dto.UpdateMemoryDto
import com.gaiaframework.gaia.core.network.dto.UpdateNotificationPreferencesDto
import com.gaiaframework.gaia.core.network.dto.VerificationTokenDto
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap
import retrofit2.http.Streaming

interface AssistantApi {
    @PATCH("assistants/{id}")
    suspend fun updateDelegation(
        @Path("id") id: String,
        @Body request: UpdateDelegationDto,
    ): AssistantDto

    @GET("assistants")
    suspend fun assistants(): AssistantListDto

    @GET("assistants/{id}")
    suspend fun assistant(
        @Path("id") id: String,
    ): AssistantEnvelopeDto

    @POST("assistants")
    suspend fun createAssistant(
        @Body body: CreateAssistantDto,
    ): AssistantDto

    @DELETE("assistants/{id}")
    suspend fun deleteAssistant(
        @Path("id") id: String,
    )
}

interface PromptApi {
    @GET("prompts")
    suspend fun prompts(): PromptListDto

    @POST("prompts")
    suspend fun createPrompt(
        @Body body: SavePromptDto,
    ): PromptEnvelopeDto

    @PUT("prompts/{id}")
    suspend fun updatePrompt(
        @Path("id") id: String,
        @Body body: SavePromptDto,
    ): PromptEnvelopeDto

    @DELETE("prompts/{id}")
    suspend fun deletePrompt(
        @Path("id") id: String,
    )
}

interface MediaApi {
    @GET("media")
    suspend fun mediaPage(
        @Query("query") query: String? = null,
        @Query("type") type: String? = null,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 48,
        @Query("sort") sort: String = "newest",
    ): MediaListDto

    @DELETE("media/{id}/library")
    suspend fun removeFromLibrary(
        @Path("id") id: String,
    ): MediaDto

    @GET("media/{id}")
    suspend fun media(
        @Path("id") id: String,
    ): MediaDto

    @DELETE("media/{id}")
    suspend fun deleteMedia(
        @Path("id") id: String,
    )
}

interface NotificationApi {
    @GET("notifications")
    suspend fun notifications(
        @Query("includeArchived") includeArchived: Boolean,
        @Query("limit") limit: Int = 100,
    ): NotificationListDto

    @GET("notifications/preferences")
    suspend fun notificationPreferences(): NotificationPreferencesDto

    @PATCH("notifications/preferences")
    suspend fun updateNotificationPreferences(
        @Body body: UpdateNotificationPreferencesDto,
    ): NotificationPreferencesDto

    @POST("notifications/push/endpoints")
    suspend fun registerPushEndpoint(
        @Body body: RegisterPushEndpointDto,
    ): PushEndpointDto

    @POST("notifications/push/endpoints/unregister")
    suspend fun unregisterPushEndpoint(
        @Body body: UnregisterPushEndpointDto,
    ): PushEndpointDto

    @POST("notifications/{id}/{action}")
    suspend fun notificationAction(
        @Path("id") id: String,
        @Path("action") action: String,
        @Body body: EmptyBodyDto,
    )

    @POST("notifications/read-all")
    suspend fun markAllNotificationsRead(
        @Body body: EmptyBodyDto,
    ): NotificationMutationDto

    @DELETE("notifications/{id}")
    suspend fun deleteNotification(
        @Path("id") id: String,
    )
}

interface IntegrationApi {
    @GET("integrations")
    suspend fun availableIntegrations(): AvailableIntegrationListDto

    @GET("integrations/connected")
    suspend fun integrations(): IntegrationAccountListDto

    @POST("integrations/oauth/start")
    suspend fun startIntegrationOAuth(
        @Body body: NativeIntegrationFlowDto,
    ): IntegrationTransactionDto

    @GET("integrations/{provider}/oauth/url")
    suspend fun integrationOAuthUrl(
        @Path("provider") provider: String,
        @Query("txnId") transactionId: String,
    ): IntegrationUrlDto

    @POST("integrations/github/app/start")
    suspend fun startGithubAppInstall(
        @Body body: NativeIntegrationFlowDto,
    ): IntegrationTransactionDto

    @GET("integrations/github/app/url")
    suspend fun githubAppInstallUrl(
        @Query("txnId") transactionId: String,
    ): IntegrationUrlDto

    @POST("integrations/github/app/oauth/start")
    suspend fun startGithubAppDiscovery(
        @Body body: NativeIntegrationFlowDto,
    ): IntegrationTransactionDto

    @GET("integrations/github/app/oauth/url")
    suspend fun githubAppDiscoveryUrl(
        @Query("txnId") transactionId: String,
    ): IntegrationUrlDto

    @GET("integrations/github/app/installations")
    suspend fun githubAppInstallations(
        @Query("scope") scope: String? = null,
    ): GithubInstallationListDto

    @GET("integrations/github/app/installations/{installationId}/repositories")
    suspend fun githubAppRepositories(
        @Path("installationId") installationId: String,
    ): com.gaiaframework.gaia.core.network.dto.GithubRepositoryListDto

    @POST("integrations/github/app/link-installation")
    suspend fun linkGithubAppInstallation(
        @Body body: LinkGithubInstallationDto,
    )

    @DELETE("integrations/{provider}")
    suspend fun disconnectIntegration(
        @Path("provider") provider: String,
        @Query("providerAccountUsername") username: String?,
        @Query("authType") authType: String?,
    )

    @PATCH("integrations/{provider}/{accountId}/primary")
    suspend fun setPrimaryIntegration(
        @Path("provider") provider: String,
        @Path("accountId") accountId: String,
    )
}

interface ConnectedDeviceApi {
    @GET("connected-devices")
    suspend fun devices(): ConnectedDeviceListDto

    @GET("connected-devices/{id}")
    suspend fun device(
        @Path("id") id: String,
    ): ConnectedDeviceDto

    @GET("connected-devices/enrollments")
    suspend fun deviceEnrollments(
        @Query("status") status: String?,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
    ): DeviceEnrollmentListDto

    @GET("connected-devices/events")
    suspend fun deviceEvents(
        @QueryMap queries: Map<String, String>,
    ): DeviceEventListDto

    @GET("connected-devices/commands")
    suspend fun deviceCommands(
        @QueryMap queries: Map<String, String>,
    ): DeviceCommandListDto

    @GET("connected-devices/event-rules")
    suspend fun eventRules(
        @Query("deviceId") deviceId: String?,
        @Query("eventType") eventType: String?,
        @Query("enabled") enabled: Boolean?,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
    ): DeviceEventRuleListDto

    @POST("connected-devices/event-rules")
    suspend fun createEventRule(
        @Body body: SaveDeviceEventRuleDto,
    ): DeviceEventRuleEnvelopeDto

    @PATCH("connected-devices/event-rules/{id}")
    suspend fun updateEventRule(
        @Path("id") id: String,
        @Body body: SaveDeviceEventRuleDto,
    ): DeviceEventRuleEnvelopeDto

    @DELETE("connected-devices/event-rules/{id}")
    suspend fun deleteEventRule(
        @Path("id") id: String,
    )

    @POST("connected-devices/enrollments/{id}/revoke")
    suspend fun revokeEnrollment(
        @Path("id") id: String,
        @Body body: EmptyBodyDto,
    ): DeviceEnrollmentEnvelopeDto

    @GET("connected-devices/{id}/connections")
    suspend fun deviceConnections(
        @Path("id") id: String,
    ): DeviceConnectionListDto

    @GET("connected-devices/{id}/audit")
    suspend fun deviceAudit(
        @Path("id") id: String,
    ): DeviceAuditListDto

    @POST("connected-devices/{id}/disconnect")
    suspend fun disconnectDevice(
        @Path("id") id: String,
        @Body body: EmptyBodyDto,
    )

    @POST("connected-devices/{id}/credentials/rotate")
    suspend fun rotateDeviceCredential(
        @Path("id") id: String,
        @Body body: EmptyBodyDto,
    ): RotatedDeviceCredentialDto

    @POST("connected-devices/{id}/revoke")
    suspend fun revokeDevice(
        @Path("id") id: String,
        @Body body: EmptyBodyDto,
    )

    @DELETE("connected-devices/{id}")
    suspend fun deleteDevice(
        @Path("id") id: String,
    )
}

fun interface ChatDefaultsApi {
    @GET("memories/chat-default")
    suspend fun chatDefault(): com.gaiaframework.gaia.core.network.dto.FreshChatDto
}

interface MemoryApi : ChatDefaultsApi {
    @GET("conversations/recall/preferences")
    suspend fun recallPreference(): com.gaiaframework.gaia.core.network.dto.ConversationRecallPreferenceDto

    @PATCH("conversations/recall/preferences")
    suspend fun setRecallPreference(
        @Body body: com.gaiaframework.gaia.core.network.dto.SetConversationRecallDto,
    ): com.gaiaframework.gaia.core.network.dto.ConversationRecallPreferenceDto

    @PUT("memories/chat-default")
    suspend fun setChatDefault(
        @Body body: com.gaiaframework.gaia.core.network.dto.FreshChatDto,
    ): com.gaiaframework.gaia.core.network.dto.FreshChatDto

    @POST("memories/organize")
    suspend fun organize(
        @Body scope: kotlinx.serialization.json.JsonObject,
    ): com.gaiaframework.gaia.core.network.dto.OrganizeMemoryReceiptDto

    @GET("memories/learning")
    suspend fun learningPreference(): com.gaiaframework.gaia.core.network.dto.MemoryLearningPreferenceDto

    @PUT("memories/learning")
    suspend fun setLearning(
        @Body body: com.gaiaframework.gaia.core.network.dto.SetMemoryLearningDto,
    ): com.gaiaframework.gaia.core.network.dto.MemoryLearningPreferenceDto

    @GET("memories/learned")
    suspend fun learnedMemories(
        @Query("cursor") cursor: String? = null,
    ): com.gaiaframework.gaia.core.network.dto.LearnedMemoryPageDto

    @PATCH("memories/learned/{id}")
    suspend fun changeLearned(
        @Path("id") id: String,
        @Body change: com.gaiaframework.gaia.core.network.dto.LearnedChangeDto,
    ): com.gaiaframework.gaia.core.network.dto.LearnedChangeReceiptDto

    @DELETE("memories/learned/{id}")
    suspend fun forgetLearned(
        @Path("id") id: String,
    )

    @GET("memories")
    suspend fun memories(
        @Query("query") query: String?,
        @Query("limit") limit: Int = 50,
        @Query("cursor") cursor: String?,
    ): MemoryPageDto

    @PATCH("memories/{id}")
    suspend fun updateMemory(
        @Path("id") id: String,
        @Body body: UpdateMemoryDto,
    ): MemoryEnvelopeDto

    @DELETE("memories/{id}")
    suspend fun deleteMemory(
        @Path("id") id: String,
    )

    @DELETE("memories")
    suspend fun clearMemories(): ClearMemoriesDto
}

interface AccountApi {
    @GET("auth/capabilities")
    suspend fun authCapabilities(): AuthCapabilitiesDto

    @GET("users/me")
    suspend fun profile(): AccountProfileDto

    @PATCH("users/me/profile")
    suspend fun updateProfileName(
        @Body body: Map<String, String>,
    ): AccountProfileDto

    @GET("auth/sessions")
    suspend fun sessions(): AuthorizationSessionListDto

    @DELETE("auth/sessions/{id}")
    suspend fun revokeSession(
        @Path("id") id: String,
    )

    @POST("auth/sessions/revoke-others")
    suspend fun revokeOtherSessions(
        @Body body: EmptyBodyDto,
    ): RevokedSessionsDto
}

fun interface HostedPasskeyApi {
    @POST("auth/passkeys/account-access/actions")
    suspend fun startHostedPasskey(
        @Body body: com.gaiaframework.gaia.core.network.dto.HostedPasskeyStartDto,
    ): com.gaiaframework.gaia.core.network.dto.HostedPasskeyResultDto
}

interface AccountAccessApi : HostedPasskeyApi {
    @DELETE("users/me/identities/{id}")
    suspend fun unlinkIdentity(
        @Path("id") id: String,
        @Header("X-Passkey-Verification-Token") verificationToken: String?,
    )

    @PATCH("users/me/authenticators/{id}")
    suspend fun renameAuthenticator(
        @Path("id") id: String,
        @Body body: RenameAuthenticatorDto,
    ): AccountProfileDto

    @DELETE("users/me/authenticators/{id}")
    suspend fun removeAuthenticator(
        @Path("id") id: String,
    )

    @POST("auth/passkeys/enrollment/start")
    suspend fun startPasskeyEnrollment(
        @Body body: StartPasskeyEnrollmentDto,
    ): PasskeyChallengeDto

    @POST("auth/passkeys/enrollment/complete")
    suspend fun completePasskeyEnrollment(
        @Body body: CompletePasskeyEnrollmentDto,
    ): AccountAuthenticatorEnvelopeDto

    @POST("auth/passkeys/step-up/start")
    suspend fun startPasskeyStepUp(
        @Body body: StartPasskeyStepUpDto,
    ): PasskeyChallengeDto

    @POST("auth/passkeys/step-up/complete")
    suspend fun completePasskeyStepUp(
        @Body body: CompletePasskeyStepUpDto,
    ): PasskeyVerificationDto

    @GET("auth/totp/status")
    suspend fun totpStatus(): TotpStatusDto

    @POST("auth/totp/enrollment/start")
    suspend fun startTotpEnrollment(
        @Body body: EmptyBodyDto,
    ): TotpEnrollmentDto

    @POST("auth/totp/enrollment/complete")
    suspend fun completeTotpEnrollment(
        @Body body: CompleteTotpEnrollmentDto,
    ): RecoveryCodesDto

    @DELETE("auth/totp")
    suspend fun disableTotp(
        @Header("X-Passkey-Verification-Token") verificationToken: String?,
    )

    @POST("auth/totp/recovery-codes/regenerate")
    suspend fun regenerateTotpRecoveryCodes(
        @Body body: VerificationTokenDto,
    ): RecoveryCodesDto

    @POST("users/me/email-sign-in-method")
    suspend fun addEmailSignIn(
        @Body body: EmailSignInDto,
    ): MessageDto

    @POST("users/me/password/change")
    suspend fun changePassword(
        @Body body: ChangePasswordDto,
    ): MessageDto

    @GET("users/me/account-email-change")
    suspend fun accountEmailChange(): AccountEmailChangeDto

    @POST("users/me/account-email-change")
    suspend fun requestAccountEmailChange(
        @Body body: RequestAccountEmailChangeDto,
    ): AccountEmailChangeDto

    @POST("users/me/account-email-change/resend")
    suspend fun resendAccountEmailChange(
        @Body body: EmptyBodyDto,
    ): AccountEmailChangeDto

    @DELETE("users/me/account-email-change")
    suspend fun cancelAccountEmailChange()

    @POST("auth/link-tokens")
    suspend fun createIdentityLinkToken(
        @Body body: BeginIdentityLinkDto,
    ): IdentityLinkResultDto
}

fun interface GoogleIdentityApi {
    @POST("auth/google/native-link/complete")
    suspend fun completeGoogleIdentityLink(
        @Body body: GoogleNativeIdentityLinkDto,
    ): IdentityLinkCompletionDto
}

fun interface RealtimeApi {
    @GET("realtime/providers")
    suspend fun realtimeProviders(): RealtimeProviderListDto
}

interface SpeechApi {
    @GET("voices")
    suspend fun voices(): SpeechPlatformListDto

    @GET("models?type=text_to_speech")
    suspend fun models(): ModelCatalogDto

    @Streaming
    @POST("speech/tts/synthesize")
    suspend fun synthesize(
        @Body body: SynthesizeSpeechDto,
    ): ResponseBody
}
