package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.chat.RunInspectionRepository
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.ConversationInspection
import com.gaiaframework.gaia.core.model.ExperienceCoverage
import com.gaiaframework.gaia.core.model.ExperienceSample
import com.gaiaframework.gaia.core.model.InspectionConfiguration
import com.gaiaframework.gaia.core.model.RunFeedback
import com.gaiaframework.gaia.core.model.RunInspection
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.di.SessionChatApi
import com.gaiaframework.gaia.core.network.dto.ExperienceBatchDto
import com.gaiaframework.gaia.core.network.dto.ExperienceCoverageDto
import com.gaiaframework.gaia.core.network.dto.ExperienceSampleDto
import com.gaiaframework.gaia.core.network.dto.RunFeedbackDto
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Provider

class NetworkRunInspectionRepository
    @Inject
    constructor(
        @SessionChatApi private val sessionsApi: Provider<GaiaApi>,
        private val auth: SessionManager,
    ) : RunInspectionRepository {
        override val sessions = auth.state.map { (it as? AuthSessionState.SignedIn)?.sessionGeneration }.distinctUntilChanged()

        override fun isCurrent(owner: Long): Boolean = (auth.state.value as? AuthSessionState.SignedIn)?.sessionGeneration == owner

        private val configurationLock = Mutex()

        @Volatile private var cached: ConfiguredSession? = null

        private data class ConfiguredSession(
            val owner: Long,
            val api: GaiaApi,
            val configuration: InspectionConfiguration,
        )

        private fun api(owner: Long): GaiaApi {
            check(isCurrent(owner))
            return checkNotNull(cached?.takeIf { it.owner == owner }).api
        }

        override suspend fun configuration(owner: Long): InspectionConfiguration =
            configurationLock.withLock {
                check(isCurrent(owner))
                cached?.takeIf { it.owner == owner }?.let { return@withLock it.configuration }

                // SessionChatApi binds the HTTP transport to this sign-in, including after an auth refresh.
                val service = sessionsApi.get()
                check(isCurrent(owner))
                val result = service.experienceConfiguration()
                check(isCurrent(owner))
                val rate = result.sampleRate.takeIf { it in 0.0..1.0 } ?: 0.0
                val config =
                    InspectionConfiguration(
                        sampleRate = rate,
                        inspectionEnabled = result.inspectionEnabled,
                        conversationInspectionEnabled = result.conversationInspectionEnabled,
                        coverageEnabled = result.coverageEnabled && rate > 0,
                    )
                cached = ConfiguredSession(owner, service, config)
                config
            }

        override suspend fun inspectConversation(
            owner: Long,
            conversationId: String,
            before: String?,
        ): ConversationInspection {
            val page = api(owner).inspectConversation(conversationId, before)
            check(isCurrent(owner) && page.conversationId == conversationId)
            return page.toInspectionModel()
        }

        override suspend fun inspect(
            owner: Long,
            runId: String,
        ): RunInspection {
            val run = api(owner).inspectRun(runId)
            check(isCurrent(owner) && run.runId == runId)
            return run.toInspectionModel()
        }

        override suspend fun sample(
            owner: Long,
            runId: String,
        ): String {
            val result = api(owner).evaluationSample(runId)
            check(isCurrent(owner))
            return result.toString()
        }

        override suspend fun feedback(
            owner: Long,
            runId: String,
            value: RunFeedback,
        ) {
            val receipt = api(owner).submitRunFeedback(runId, RunFeedbackDto(value.rating, value.reason))
            check(isCurrent(owner) && receipt.ok)
        }

        override suspend fun experience(
            owner: Long,
            samples: List<ExperienceSample>,
            coverage: List<ExperienceCoverage>,
        ) {
            val service = api(owner)
            val config = cached?.takeIf { it.owner == owner }?.configuration ?: return
            if (config.sampleRate <= 0) return
            val counts =
                coverage.takeIf { config.coverageEnabled }?.map {
                    ExperienceCoverageDto(it.stage, it.outcome, it.count)
                }
            if (samples.isEmpty() && counts.isNullOrEmpty()) return
            require(samples.size <= 24 && coverage.size <= 21)
            val data = samples.map { ExperienceSampleDto(it.stage, it.durationMs) }
            service.reportExperience(ExperienceBatchDto("android", data, counts))
        }
    }
