package com.korebit.roxy.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.korebit.roxy.RoxyApp
import java.util.concurrent.TimeUnit

/** Syncs as soon as there is a connection, even if the app was closed. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        when ((applicationContext as RoxyApp).container.synchronizer.sync()) {
            SyncState.Offline -> Result.retry()
            // Retrying does not fix a rejection; the next change will trigger another attempt.
            else -> Result.success()
        }

    companion object {
        fun schedule(context: Context) {
            val work = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
                .build()
            // If one is already running, this one runs after it and so includes the latest change.
            WorkManager.getInstance(context)
                .enqueueUniqueWork("sync", ExistingWorkPolicy.APPEND_OR_REPLACE, work)
        }
    }
}
