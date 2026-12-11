package eu.kanade.tachiyomi.data.sync

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkQuery
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.zacsweers.metro.Inject
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.SyncStatus
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.di.appGraph
import eu.kanade.tachiyomi.util.system.isOnline
import eu.kanade.tachiyomi.util.system.isRunning
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

class SyncDataJob(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    // ANK -->
    init {
        context.appGraph.inject(this)
    }
    // ANK <--

    private val notifier = SyncNotifier(context)

    // KMK -->
    // ANK -->
    @Inject private lateinit var syncStatus: SyncStatus
    // ANK <--
    // KMK <--

    override suspend fun doWork(): Result {
        if (tags.contains(TAG_AUTO)) {
            if (!context.isOnline()) {
                return Result.retry()
            }
            // Find a running manual worker. If exists, try again later
            if (context.workManager.isRunning(TAG_MANUAL)) {
                return Result.retry()
            }
        }

        // ANK: scheduled and one-off runs have different WorkManager names, so their runs are serialized here
        if (!runMutex.tryLock()) return Result.retry()

        return try {
            // KMK -->
            syncStatus.start()
            // KMK <--
            setForegroundSafely()
            // ANK -->
            val outcome = SyncManager(context).syncData(
                forceFull = inputData.getBoolean(KEY_FORCE_FULL, false),
                forcePush = inputData.getBoolean(KEY_FORCE_PUSH, false),
            )
            // An incomplete transfer is retried with backoff; only a scheduled run, since a manual one
            // reports its error and the user decides (KNS)
            // Only a completed apply is a success (Komikku fork): a failed run is never reported as one
            when (outcome) {
                SyncRunOutcome.SUCCESS -> Result.success()
                SyncRunOutcome.RETRY ->
                    if (tags.contains(TAG_AUTO) && runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
                SyncRunOutcome.PERMANENT_FAILURE -> Result.failure()
            }
            // ANK <--
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            logcat(LogPriority.ERROR, e)
            notifier.showSyncError(e.message)
            Result.failure()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            notifier.showSyncError(e.message)
            if (tags.contains(TAG_AUTO) && runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        } finally {
            try {
                // KMK -->
                syncStatus.stop()
                // KMK <--
            } finally {
                runMutex.unlock()
            }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        return ForegroundInfo(
            Notifications.ID_SYNC_PROGRESS,
            notifier.showSyncProgress().build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    companion object {
        private const val TAG_JOB = "SyncDataJob"

        // ANK: a scheduled run retries a failed transfer a few times before waiting for its next period
        private const val MAX_RETRIES = 3
        private const val TAG_AUTO = "$TAG_JOB:auto"
        const val TAG_MANUAL = "$TAG_JOB:manual"

        // ANK -->
        private const val TAG_ONCE = "$TAG_JOB:once"
        private val runMutex = Mutex()

        // Komikku fork: an automatic run waits for a connection and backs off, instead of starting offline
        // and burning its attempts; a manual run starts at once and reports what happened.
        private fun <B : WorkRequest.Builder<B, *>> B.retryWhenConnected(): B =
            setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1L, TimeUnit.MINUTES)
        // ANK <--

        fun isRunning(context: Context): Boolean {
            return context.workManager.isRunning(TAG_JOB)
        }

        fun setupTask(context: Context, prefInterval: Int? = null) {
            val syncPreferences = context.appGraph.syncPreferences
            val interval = prefInterval ?: syncPreferences.syncInterval().get()

            if (interval > 0) {
                val request = PeriodicWorkRequestBuilder<SyncDataJob>(
                    interval.toLong(),
                    TimeUnit.MINUTES,
                    10,
                    TimeUnit.MINUTES,
                )
                    .retryWhenConnected()
                    .addTag(TAG_JOB)
                    .addTag(TAG_AUTO)
                    .build()

                context.workManager.enqueueUniquePeriodicWork(TAG_AUTO, ExistingPeriodicWorkPolicy.UPDATE, request)
            } else {
                context.workManager.cancelUniqueWork(TAG_AUTO)
            }
        }

        // ANK -->
        private const val KEY_FORCE_FULL = "force_full"
        private const val KEY_FORCE_PUSH = "force_push"
        // ANK <--

        fun startNow(
            context: Context,
            manual: Boolean = false,
            // ANK -->
            forceFull: Boolean = false,
            forcePush: Boolean = false,
            // ANK <--
        ) {
            // ANK: one-off automatic runs have their own name; under the periodic job's name KEEP dropped them
            val tag = if (manual) TAG_MANUAL else TAG_ONCE
            val request = OneTimeWorkRequestBuilder<SyncDataJob>()
                .let { if (manual) it else it.retryWhenConnected() }
                .addTag(TAG_JOB)
                .addTag(if (manual) TAG_MANUAL else TAG_AUTO)
                // ANK -->
                .setInputData(workDataOf(KEY_FORCE_FULL to forceFull, KEY_FORCE_PUSH to forcePush))
                // ANK <--
                .build()
            // A force request is queued behind a run instead of being dropped for it (Komikku fork)
            val policy = if (forceFull || forcePush) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
            context.workManager.enqueueUniqueWork(tag, policy, request)
        }

        fun stop(context: Context) {
            // KMK -->
            val syncPreferences = context.appGraph.syncPreferences
            val syncEnabled = syncPreferences.isSyncEnabled()
            // KMK <--
            val wm = context.workManager
            val workQuery = WorkQuery.Builder.fromTags(listOf(TAG_JOB, TAG_AUTO, TAG_MANUAL))
                .addStates(listOf(WorkInfo.State.RUNNING))
                .build()
            wm.getWorkInfos(workQuery).get()
                // Should only return one work but just in case
                .forEach {
                    wm.cancelWorkById(it.id)
                    // KMK -->
                    val syncStatus: SyncStatus = context.appGraph.syncStatus
                    syncStatus.stop()
                    // KMK <--

                    // Re-enqueue cancelled scheduled work
                    if (/* KMK --> */ syncEnabled /* KMK <-- */ && it.tags.contains(TAG_AUTO)) {
                        setupTask(context)
                    }
                }
        }
    }
}
