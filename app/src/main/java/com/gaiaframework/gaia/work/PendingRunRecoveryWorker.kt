package com.gaiaframework.gaia.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.RunExecutionPause
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
internal class PendingRunRecoveryWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted parameters: WorkerParameters,
        private val sessions: SessionManager,
        private val runs: RunRepository,
    ) : CoroutineWorker(appContext, parameters) {
        override suspend fun doWork(): Result {
            restoreSessionIfNeeded()
            if (sessions.state.value !is AuthSessionState.SignedIn) return retryOrFinish()
            val runId = runs.pendingRunId() ?: return Result.success()
            return runCatching { runs.recovery(runId) }
                .fold(::resultForRecovery) { retryOrFinish() }
        }

        private suspend fun restoreSessionIfNeeded() {
            if (sessions.state.value is AuthSessionState.Restoring) sessions.restore()
        }

        private fun resultForRecovery(snapshot: RunRecovery): Result =
            if (RunExecutionPause.from(snapshot.run.status, snapshot.statusDetail ?: snapshot.run.statusDetail) != null) {
                Result.success()
            } else {
                when (snapshot.run.status) {
                    RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED -> Result.success()
                    else -> retryOrFinish()
                }
            }

        private fun retryOrFinish(): Result = if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()

        private companion object {
            const val MAX_ATTEMPTS = 5
        }
    }
