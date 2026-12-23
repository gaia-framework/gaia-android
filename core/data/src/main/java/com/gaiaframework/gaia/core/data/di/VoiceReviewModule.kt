package com.gaiaframework.gaia.core.data.di

import com.gaiaframework.gaia.core.data.features.NetworkVoiceRepository
import com.gaiaframework.gaia.core.data.store.ProtoVoiceApprovalDecisionStore
import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceApprovalDecisionStore
import com.gaiaframework.gaia.core.domain.voice.VoiceCallContext
import com.gaiaframework.gaia.core.domain.voice.VoiceCallReview
import com.gaiaframework.gaia.core.domain.voice.VoiceEntryPlayback
import com.gaiaframework.gaia.core.domain.voice.VoiceRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceSessionHistory
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object VoiceReviewModule {
    @Provides
    fun repository(implementation: NetworkVoiceRepository): VoiceRepository = implementation

    @Provides
    fun decisions(implementation: ProtoVoiceApprovalDecisionStore): VoiceApprovalDecisionStore = implementation

    @Provides
    fun context(
        voices: VoiceRepository,
        conversations: ConversationRepository,
        settings: SettingsRepository,
        teams: AgentTeamRepository,
    ): VoiceCallContext = VoiceCallContext(voices, conversations, settings, teams)

    @Provides
    fun entryPlayback(
        voices: VoiceRepository,
        media: MediaRepository,
        sessions: VoiceSessions,
    ): VoiceEntryPlayback = VoiceEntryPlayback(voices, media, sessions)

    // A separate read model for each owning ViewModel; no global UI or signed-URL cache.
    @Provides
    @Suppress("LongParameterList") // Per-owner read model requires its canonical repositories and decision store.
    fun review(
        runs: RunRepository,
        media: MediaRepository,
        conversations: ConversationRepository,
        decisions: VoiceApprovalDecisionStore,
        voices: VoiceRepository,
        subagents: SubagentRepository,
    ): VoiceCallReview = VoiceCallReview(runs, media, conversations, decisions, voices, subagents)

    @Provides
    fun history(
        repository: VoiceRepository,
        review: VoiceCallReview,
    ): VoiceSessionHistory = VoiceSessionHistory(repository, review)
}
