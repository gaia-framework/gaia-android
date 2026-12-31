package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.chat.NetworkAnswerRepository
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.chat.NetworkRunInspectionRepository
import com.gaiaframework.gaia.core.data.chat.NetworkRunRepository
import com.gaiaframework.gaia.core.data.features.NetworkAccountRepository
import com.gaiaframework.gaia.core.data.features.NetworkAccountSecurityRepository
import com.gaiaframework.gaia.core.data.features.NetworkAssistantRepository
import com.gaiaframework.gaia.core.data.features.NetworkAuthorizationSessionRepository
import com.gaiaframework.gaia.core.data.features.NetworkConnectedDeviceRepository
import com.gaiaframework.gaia.core.data.features.NetworkIdentityRepository
import com.gaiaframework.gaia.core.data.features.NetworkIntegrationRepository
import com.gaiaframework.gaia.core.data.features.NetworkMcpRepository
import com.gaiaframework.gaia.core.data.features.NetworkMediaRepository
import com.gaiaframework.gaia.core.data.features.NetworkMemoryRepository
import com.gaiaframework.gaia.core.data.features.NetworkNotificationRepository
import com.gaiaframework.gaia.core.data.features.NetworkProjectsRepository
import com.gaiaframework.gaia.core.data.features.NetworkPromptRepository
import com.gaiaframework.gaia.core.data.features.NetworkRealtimeRepository
import com.gaiaframework.gaia.core.data.features.NetworkScheduledTaskRepository
import com.gaiaframework.gaia.core.data.features.NetworkSpeechRepository
import com.gaiaframework.gaia.core.data.features.NetworkSystemStatusRepository
import com.gaiaframework.gaia.core.data.features.NetworkWatcherRepository
import com.gaiaframework.gaia.core.data.features.NetworkWorkflowRepository
import com.gaiaframework.gaia.core.data.features.ProtoSettingsRepository
import com.gaiaframework.gaia.core.data.features.activity.NetworkActivityRepository
import com.gaiaframework.gaia.core.data.features.insights.NetworkInsightDiscussion
import com.gaiaframework.gaia.core.data.features.insights.NetworkInsightRepository
import com.gaiaframework.gaia.core.data.store.ProtoChatDraftStore
import com.gaiaframework.gaia.core.data.store.ProtoRunRecoveryStore
import com.gaiaframework.gaia.core.data.store.ProtoSecureSessionStore
import com.gaiaframework.gaia.core.data.store.ProtoUserEventCursorStore
import com.gaiaframework.gaia.core.domain.auth.SecureSessionStore
import com.gaiaframework.gaia.core.domain.chat.AnswerRepository
import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunInspectionRepository
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.AccountRepository
import com.gaiaframework.gaia.core.domain.features.AccountSecurityRepository
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.AuthorizationSessionRepository
import com.gaiaframework.gaia.core.domain.features.ConnectedDeviceRepository
import com.gaiaframework.gaia.core.domain.features.IdentityRepository
import com.gaiaframework.gaia.core.domain.features.InsightDiscussion
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.IntegrationRepository
import com.gaiaframework.gaia.core.domain.features.McpRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.domain.features.MemoryRepository
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.features.ProjectsRepository
import com.gaiaframework.gaia.core.domain.features.PromptRepository
import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.domain.features.ScheduledTaskRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.domain.features.SystemStatusRepository
import com.gaiaframework.gaia.core.domain.features.UserEventCursorStore
import com.gaiaframework.gaia.core.domain.features.WatcherRepository
import com.gaiaframework.gaia.core.domain.features.WorkflowRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
interface ScheduledTaskDataModule {
    @Binds
    fun bindWorkflowRepository(implementation: NetworkWorkflowRepository): WorkflowRepository

    @Binds
    fun bindWatcherRepository(implementation: NetworkWatcherRepository): WatcherRepository

    @Binds
    fun bindScheduledTaskRepository(implementation: NetworkScheduledTaskRepository): ScheduledTaskRepository
}

@Module
@InstallIn(SingletonComponent::class)
interface IdentityDataModule {
    @Binds
    fun bindActivityRepository(implementation: NetworkActivityRepository): ActivityRepository

    @Binds
    fun bindInsightDiscussion(implementation: NetworkInsightDiscussion): InsightDiscussion

    @Binds
    fun bindInsightRepository(implementation: NetworkInsightRepository): InsightRepository

    @Binds
    fun bindIdentityRepository(implementation: NetworkIdentityRepository): IdentityRepository
}

@Module
@InstallIn(SingletonComponent::class)
fun interface ProjectsDataModule {
    @Binds
    fun projects(implementation: NetworkProjectsRepository): ProjectsRepository
}

@Module
@InstallIn(SingletonComponent::class)
interface AnswerDataModule {
    @Binds @Singleton
    fun bindInspectionRepository(implementation: NetworkRunInspectionRepository): RunInspectionRepository

    @Binds
    fun bindAnswerRepository(implementation: NetworkAnswerRepository): AnswerRepository
}

@Module
@InstallIn(SingletonComponent::class)
interface DataModule {
    @Binds
    @Singleton
    fun bindSecureSessionStore(implementation: ProtoSecureSessionStore): SecureSessionStore

    @Binds
    @Singleton
    fun bindConversationRepository(implementation: NetworkConversationRepository): ConversationRepository

    @Binds
    @Singleton
    fun bindRunRecoveryStore(implementation: ProtoRunRecoveryStore): RunRecoveryStore

    @Binds
    @Singleton
    fun bindRunRepository(implementation: NetworkRunRepository): RunRepository

    @Binds @Singleton
    fun bindAssistantRepository(implementation: NetworkAssistantRepository): AssistantRepository

    @Binds @Singleton
    fun bindPromptRepository(implementation: NetworkPromptRepository): PromptRepository

    @Binds @Singleton
    fun bindMediaRepository(implementation: NetworkMediaRepository): MediaRepository

    @Binds @Singleton
    fun bindNotificationRepository(implementation: NetworkNotificationRepository): NotificationRepository

    @Binds @Singleton
    fun bindIntegrationRepository(implementation: NetworkIntegrationRepository): IntegrationRepository

    @Binds
    @Singleton
    fun bindConnectedDeviceRepository(implementation: NetworkConnectedDeviceRepository): ConnectedDeviceRepository

    @Binds @Singleton
    fun bindMemoryRepository(implementation: NetworkMemoryRepository): MemoryRepository

    @Binds @Singleton
    fun bindAccountRepository(implementation: NetworkAccountRepository): AccountRepository

    @Binds
    @Singleton
    fun bindAccountSecurityRepository(implementation: NetworkAccountSecurityRepository): AccountSecurityRepository

    @Binds
    @Singleton
    fun bindAuthorizationSessionRepository(implementation: NetworkAuthorizationSessionRepository): AuthorizationSessionRepository

    @Binds @Singleton
    fun bindRealtimeRepository(implementation: NetworkRealtimeRepository): RealtimeRepository

    @Binds
    @Singleton
    fun bindSpeechRepository(implementation: NetworkSpeechRepository): SpeechRepository

    @Binds
    @Singleton
    fun bindSystemStatusRepository(implementation: NetworkSystemStatusRepository): SystemStatusRepository
}

@Module
@InstallIn(SingletonComponent::class)
interface StateDataModule {
    @Binds
    @Singleton
    fun bindChatDraftStore(implementation: ProtoChatDraftStore): ChatDraftStore

    @Binds
    @Singleton
    fun bindSettingsRepository(implementation: ProtoSettingsRepository): SettingsRepository

    @Binds
    @Singleton
    fun bindUserEventCursorStore(implementation: ProtoUserEventCursorStore): UserEventCursorStore
}

@Module
@InstallIn(SingletonComponent::class)
fun interface McpDataModule {
    @Binds
    fun bindMcpRepository(implementation: NetworkMcpRepository): McpRepository
}
