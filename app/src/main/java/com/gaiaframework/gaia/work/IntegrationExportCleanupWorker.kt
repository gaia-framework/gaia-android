package com.gaiaframework.gaia.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.gaiaframework.gaia.IntegrationExportFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class IntegrationExportCleanupWorker(
    appContext: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            IntegrationExportFiles(applicationContext.cacheDir).cleanExpired()
            Result.success()
        }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<IntegrationExportCleanupWorker>(15, TimeUnit.MINUTES).build()
            WorkManager
                .getInstance(
                    context,
                ).enqueueUniquePeriodicWork("integration-export-cleanup", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
