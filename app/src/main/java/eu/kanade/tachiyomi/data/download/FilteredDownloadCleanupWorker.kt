package eu.kanade.tachiyomi.data.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import eu.kanade.tachiyomi.di.applicationGraph
import eu.kanade.tachiyomi.util.system.workManager
import exh.log.xLogE
import kotlinx.coroutines.CancellationException
import tachiyomi.core.common.util.lang.launchIO
import java.util.concurrent.TimeUnit

// ANK -->
/** Runs [FilteredDownloadCleanupService] every hour while the setting is on (Komi-kun #113). */
class FilteredDownloadCleanupWorker(
    context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        if (!applicationGraph.downloadPreferences.removeFilteredDownloads().get()) return Result.success()
        return try {
            applicationGraph.filteredDownloadCleanupService.run(inputData.getBoolean(KEY_DISCOVER_ONLY, false))
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Failures of one entry stay inside the service; the queue waits for the next pass
            xLogE("Failed to clean up filtered downloads", e)
            Result.success()
        }
    }

    companion object {
        private const val TAG = "FilteredDownloadCleanup"
        private const val WORK_NAME_IMMEDIATE = "FilteredDownloadCleanup-immediate"
        private const val KEY_DISCOVER_ONLY = "discover_only"

        /** Schedules the sweep, or cancels it and clears its queue when [enabled] is off. */
        fun setupTask(context: Context, enabled: Boolean) {
            if (!enabled) {
                context.workManager.cancelUniqueWork(TAG)
                context.workManager.cancelUniqueWork(WORK_NAME_IMMEDIATE)
                launchIO {
                    try {
                        applicationGraph.filteredDownloadCleanupService.clearPending()
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        xLogE("Failed to clear the pending download deletions", e)
                    }
                }
                return
            }
            val request = PeriodicWorkRequestBuilder<FilteredDownloadCleanupWorker>(1, TimeUnit.HOURS, 15, TimeUnit.MINUTES)
                .addTag(TAG)
                .build()
            context.workManager.enqueueUniquePeriodicWork(TAG, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        /** A discovery-only pass, so what is already hidden starts its grace period now. */
        fun enqueueImmediate(context: Context) {
            val request = OneTimeWorkRequestBuilder<FilteredDownloadCleanupWorker>()
                .setInputData(workDataOf(KEY_DISCOVER_ONLY to true))
                .build()
            context.workManager.enqueueUniqueWork(WORK_NAME_IMMEDIATE, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
// ANK <--
