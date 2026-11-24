package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.asFlow
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.di.appGraph
import eu.kanade.tachiyomi.util.system.NetworkState
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.domain.download.service.DownloadPreferences
import uy.kohesive.injekt.api.get
import kotlin.time.Duration.Companion.seconds

/**
 * This worker is used to manage the downloader. The system can decide to stop the worker, in
 * which case the downloader is also stopped. It's also stopped while there's no network available.
 */
class DownloadJob(private val context: Context, workerParams: WorkerParameters) : CoroutineWorker(context, workerParams) {

    // ANK -->
    init {
        context.appGraph.inject(this)
    }
    // ANK <--

    // ANK -->
    @Inject private lateinit var downloadManager: DownloadManager

    @Inject private lateinit var downloadPreferences: DownloadPreferences
    // ANK <--

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = applicationContext.notificationBuilder(Notifications.CHANNEL_DOWNLOADER_PROGRESS) {
            setContentTitle(applicationContext.getString(R.string.download_notifier_downloader_title))
            setSmallIcon(android.R.drawable.stat_sys_download)
            setColor(ContextCompat.getColor(applicationContext, R.color.ic_launcher))
            setLargeIcon(BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher_foreground))
        }.build()
        return ForegroundInfo(
            Notifications.ID_DOWNLOAD_EPISODE_PROGRESS,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    override suspend fun doWork(): Result {
        // ANK --> The worker owns the downloader run, adapted from mihonapp/mihon 01d302feb
        var networkIssue = networkIssue()
        if (networkIssue != null) {
            downloadManager.downloaderStop(networkIssue)
            return Result.failure()
        }

        if (!downloadManager.downloaderStart()) return Result.failure()
        val runId = downloadManager.downloaderRunId
        // A replacement worker may already have started a newer run, which this one must not stop
        val ownsRun = { downloadManager.isRunning && downloadManager.downloaderRunId == runId }

        try {
            setForegroundSafely()

            while (networkIssue == null && ownsRun()) {
                delay(1.seconds)
                networkIssue = networkIssue()
            }
        } finally {
            if (ownsRun() && (networkIssue != null || isStopped)) {
                downloadManager.downloaderStop(networkIssue)
            }
        }

        return Result.success()
        // ANK <--
    }

    // ANK -->
    private fun networkIssue(): String? {
        val state = applicationContext.activeNetworkState()
        return when (state.downloadBlock(downloadPreferences.downloadOnlyOverWifi().get())) {
            DownloadNetworkBlock.OFFLINE -> applicationContext.getString(R.string.download_notifier_no_network)
            DownloadNetworkBlock.WIFI_REQUIRED -> applicationContext.getString(R.string.download_notifier_text_only_wifi)
            null -> null
        }
    }
    // ANK <--

    companion object {
        private const val TAG = "Downloader"

        fun start(context: Context) {
            val request = OneTimeWorkRequestBuilder<DownloadJob>()
                .addTag(TAG)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(TAG, ExistingWorkPolicy.REPLACE, request)
        }

        fun isRunningFlow(context: Context): Flow<Boolean> {
            return WorkManager.getInstance(context)
                .getWorkInfosForUniqueWorkLiveData(TAG)
                .asFlow()
                .map { list -> list.count { it.state == WorkInfo.State.RUNNING } == 1 }
        }
    }
}

// ANK -->
internal enum class DownloadNetworkBlock { OFFLINE, WIFI_REQUIRED }

/** Why downloads cannot run on this network, or null if they can. Ethernet counts like Wi-Fi. */
internal fun NetworkState.downloadBlock(requireWifi: Boolean): DownloadNetworkBlock? = when {
    !isOnline -> DownloadNetworkBlock.OFFLINE
    requireWifi && !isWifi && !isEthernet -> DownloadNetworkBlock.WIFI_REQUIRED
    else -> null
}
// ANK <--
