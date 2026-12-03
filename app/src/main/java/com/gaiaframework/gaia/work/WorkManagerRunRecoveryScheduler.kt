package com.gaiaframework.gaia.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class WorkManagerRunRecoveryScheduler
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : RunRecoveryScheduler {
        override suspend fun schedule() {
            val request =
                OneTimeWorkRequestBuilder<PendingRunRecoveryWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, MINIMUM_BACKOFF_SECONDS, TimeUnit.SECONDS)
                    .build()
            workManager().enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request).await()
        }

        override suspend fun cancel() {
            workManager().cancelUniqueWork(WORK_NAME).await()
        }

        private fun workManager(): WorkManager = WorkManager.getInstance(context)

        private companion object {
            const val WORK_NAME = "pending-run-recovery"
            const val MINIMUM_BACKOFF_SECONDS = 30L
        }
    }

@Module
@InstallIn(SingletonComponent::class)
internal abstract class RunRecoveryWorkModule {
    @Binds
    @Singleton
    abstract fun bindRunRecoveryScheduler(implementation: WorkManagerRunRecoveryScheduler): RunRecoveryScheduler
}
