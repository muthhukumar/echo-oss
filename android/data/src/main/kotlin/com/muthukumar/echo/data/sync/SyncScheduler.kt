package com.muthukumar.echo.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Schedules uploads with WorkManager: they run when there is a network, and retry with backoff. */
@Singleton
class SyncScheduler @Inject constructor(@ApplicationContext private val context: Context) {

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Upload pending entries (and synced settings, and the learned-data backup when due). */
    fun requestSync(forceBackup: Boolean = false) {
        val work = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(SyncWorker.FORCE_BACKUP to forceBackup))
            .build()
        // Append so a message saved while an upload runs is picked up by the next run.
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }

    /** A daily run, so the learned-data backup happens even on days with nothing captured. */
    fun schedulePeriodic() {
        val work = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, work)
    }

    companion object {
        const val UNIQUE = "echo-sync"
        const val PERIODIC = "echo-sync-daily"
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun cloudSync(): CloudSync }

    override suspend fun doWork(): Result {
        val sync = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java).cloudSync()
        return try {
            sync.run(forceBackup = inputData.getBoolean(FORCE_BACKUP, false))
            Result.success()
        } catch (t: Throwable) {
            Log.w("EchoSync", "sync failed (attempt ${runAttemptCount + 1})", t)
            sync.recordError(t)
            if (runAttemptCount < 8) Result.retry() else Result.failure()
        }
    }

    companion object { const val FORCE_BACKUP = "force_backup" }
}
