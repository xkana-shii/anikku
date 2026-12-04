package eu.kanade.tachiyomi.data.player.service

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.model.HttpServer
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.di.applicationGraph
import eu.kanade.tachiyomi.util.system.notificationBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.ank.AMR
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

// ANK -->
/**
 * Runs the server a source returns from `createHttpServer()` while its videos play, download or are
 * handed to another app (Aniyomi #2348, #2368). Starting it again for another source replaces it.
 */
class HttpServerService : Service() {

    private var httpServer: HttpServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        _isRunning.update { false }
        httpServer?.stop()
        httpServer = null

        val sourceId = intent?.getLongExtra(EXTRA_SOURCE_ID, -1L) ?: -1L
        val server = try {
            (applicationGraph.sourceManager.get(sourceId) as? AnimeHttpSource)?.createHttpServer()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to create http server" }
            null
        }
        if (server == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            server.start()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to start http server" }
        }
        if (!server.isRunning()) {
            stopSelf()
            return START_NOT_STICKY
        }
        httpServer = server
        port = server.listeningPort
        runningSourceId = sourceId

        val stopIntent = PendingIntent.getService(
            this,
            0,
            Intent(this, HttpServerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = notificationBuilder(Notifications.CHANNEL_HTTP_SERVER) {
            setSmallIcon(R.drawable.ic_dns_24dp)
            setColor(ContextCompat.getColor(this@HttpServerService, R.color.ic_launcher))
            setLargeIcon(BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher_foreground))
            setContentTitle(stringResource(MR.strings.app_name))
            setContentText(stringResource(AMR.strings.http_server_is_running))
            addAction(R.drawable.ic_close_24dp, stringResource(MR.strings.action_close), stopIntent)
            setAutoCancel(false)
            setOngoing(true)
            setUsesChronometer(true)
        }.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(Notifications.ID_HTTP_SERVER, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(Notifications.ID_HTTP_SERVER, notification)
        }

        _isRunning.update { true }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        _isRunning.update { false }
        runningSourceId = null
        httpServer?.stop()
        httpServer = null
        super.onDestroy()
    }

    companion object {
        private const val NAME = "HttpServerService"
        private val ACTION_STOP = "${BuildConfig.APPLICATION_ID}.$NAME.ACTION_STOP"
        private const val EXTRA_SOURCE_ID = "$NAME.EXTRA_SOURCE_ID"

        private val _isRunning = MutableStateFlow(false)
        val isRunning = _isRunning.asStateFlow()

        @Volatile
        var port: Int = 0
            private set

        @Volatile
        private var runningSourceId: Long? = null

        /**
         * Starts the server for [sourceId] and waits for it. Returns whether it runs and its port.
         */
        suspend fun start(context: Context, sourceId: Long, timeout: Duration = 5.seconds): Pair<Boolean, Int> {
            // Restarting would move it to another port under whatever already plays from it
            if (isRunning.value && runningSourceId == sourceId) return true to port
            _isRunning.update { false }
            try {
                context.startService(
                    Intent(context, HttpServerService::class.java).putExtra(EXTRA_SOURCE_ID, sourceId),
                )
            } catch (e: Exception) {
                // Not allowed to start a service from the background
                logcat(LogPriority.ERROR, e) { "Failed to start http server service" }
                return false to 0
            }
            val ready = withTimeoutOrNull(timeout) { isRunning.first { it } }
            return (ready == true) to port
        }

        fun stop(context: Context) {
            if (!isRunning.value) return
            context.stopService(Intent(context, HttpServerService::class.java))
        }
    }
}
// ANK <--
