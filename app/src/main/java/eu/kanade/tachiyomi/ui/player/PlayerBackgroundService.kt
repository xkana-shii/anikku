package eu.kanade.tachiyomi.ui.player

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.session.MediaSession
import android.os.Build
import android.os.IBinder
import android.support.v4.media.session.MediaSessionCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.notificationBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import androidx.media.app.NotificationCompat as MediaNotificationCompat

// ANK -->
/**
 * Keeps the app alive while the player plays on after the user leaves it, and shows the media
 * notification that controls it. [PlayerMediaHolder] owns the playback, so the player activity can
 * be destroyed meanwhile: this only mirrors its [State] and passes the notification's buttons back
 * through [actions]. Swiping the notification away closes the player.
 */
class PlayerBackgroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var foreground = false

    /** Whether the service reached the foreground once; until then it must, within the start deadline. */
    private var started = false

    /** [currentGeneration] when this instance was created; a stop() since then means this instance's end was asked for. */
    private var generation = 0

    override fun onBind(intent: Intent?): IBinder? = null

    private val dismissReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            close()
        }
    }

    override fun onCreate() {
        super.onCreate()
        generation = currentGeneration
        ContextCompat.registerReceiver(
            this,
            dismissReceiver,
            IntentFilter(ACTION_DISMISSED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        state.filterNotNull().onEach(::show).launchIn(scope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> _actions.tryEmit(Action.PlayPause)
            ACTION_CLOSE -> {
                close()
                return START_NOT_STICKY
            }
            else -> state.value?.let(::show) ?: stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun show(state: State) {
        val notification = notificationBuilder(Notifications.CHANNEL_PLAYER_BACKGROUND) {
            setSmallIcon(R.drawable.ic_launcher_monochrome)
            setColor(ContextCompat.getColor(this@PlayerBackgroundService, R.color.ic_launcher))
            setContentTitle(state.title)
            setContentText(state.subtitle)
            // Not ongoing: some launchers (One UI) hide an ongoing notification on a swipe without deleting
            // it, so the delete intent that stops the playback never came (Animiru PR #206)
            setShowWhen(false)
            setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            setContentIntent(
                PendingIntent.getActivity(
                    this@PlayerBackgroundService,
                    0,
                    Intent(this@PlayerBackgroundService, PlayerActivity::class.java)
                        .putExtra(PlayerActivity.EXTRA_RETURN_FROM_BACKGROUND, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            // A broadcast, not a service start: a backgrounded app may be refused one from a dismissal
            setDeleteIntent(
                PendingIntent.getBroadcast(
                    this@PlayerBackgroundService,
                    3,
                    Intent(ACTION_DISMISSED).setPackage(packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            addAction(
                if (state.paused) R.drawable.ic_play_arrow_24dp else R.drawable.ic_pause_24dp,
                stringResource(if (state.paused) AYMR.strings.action_play else MR.strings.action_pause),
                serviceIntent(ACTION_PLAY_PAUSE, 1),
            )
            addAction(R.drawable.ic_close_24dp, stringResource(MR.strings.action_close), serviceIntent(ACTION_CLOSE, 2))
            setStyle(
                MediaNotificationCompat.MediaStyle()
                    .setMediaSession(state.session?.let { MediaSessionCompat.Token.fromToken(it) })
                    .setShowActionsInCompactView(0, 1),
            )
        }.build()

        // Paused, the service leaves the foreground so the notification can be swiped away: Android does not let the
        // user dismiss a media notification while its service is in the foreground, and the swipe only hid the card.
        // The process stays alive meanwhile through the started service and the player's media session.
        if (state.paused && started) {
            if (foreground) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
                foreground = false
            }
            getSystemService(android.app.NotificationManager::class.java)
                .notify(Notifications.ID_PLAYER_BACKGROUND, notification)
            return
        }
        if (foreground) {
            getSystemService(android.app.NotificationManager::class.java)
                .notify(Notifications.ID_PLAYER_BACKGROUND, notification)
            return
        }
        try {
            ServiceCompat.startForeground(
                this,
                Notifications.ID_PLAYER_BACKGROUND,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    0
                },
            )
            foreground = true
            started = true
        } catch (e: Exception) {
            if (started) {
                // Resumed from somewhere that may not start a foreground service: keep the notification as it is
                logcat(LogPriority.WARN, e) { "Could not return the player to the foreground" }
                getSystemService(android.app.NotificationManager::class.java)
                    .notify(Notifications.ID_PLAYER_BACKGROUND, notification)
            } else {
                logcat(LogPriority.ERROR, e) { "Failed to keep the player in the background" }
                stopSelf()
            }
        }
    }

    private fun close() {
        currentGeneration++
        // Not running any more: the player closing because of this must not keep itself alive for it
        state.value = null
        _actions.tryEmit(Action.Close)
        stopSelf()
    }

    private fun serviceIntent(action: String, requestCode: Int) = PendingIntent.getService(
        this,
        requestCode,
        Intent(this, PlayerBackgroundService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    override fun onDestroy() {
        unregisterReceiver(dismissReceiver)
        // Stopped by the system rather than by close() or stop(), which clear the state first (likely while paused,
        // out of the foreground): nothing keeps the process up for the player any more, so it closes too instead of
        // holding a native player nobody can reach
        if (PlayerLifecycle.serviceStopClosesPlayer(state.value != null, generation, currentGeneration)) {
            state.value = null
            _actions.tryEmit(Action.Close)
        }
        scope.cancel()
        foreground = false
        started = false
        getSystemService(android.app.NotificationManager::class.java).cancel(Notifications.ID_PLAYER_BACKGROUND)
        super.onDestroy()
    }

    data class State(
        val title: String,
        val subtitle: String,
        val paused: Boolean,
        val session: MediaSession.Token?,
    )

    enum class Action { PlayPause, Close }

    companion object {
        private const val NAME = "PlayerBackgroundService"
        private val ACTION_PLAY_PAUSE = "${BuildConfig.APPLICATION_ID}.$NAME.PLAY_PAUSE"
        private val ACTION_CLOSE = "${BuildConfig.APPLICATION_ID}.$NAME.CLOSE"
        private val ACTION_DISMISSED = "${BuildConfig.APPLICATION_ID}.$NAME.DISMISSED"

        private val state = MutableStateFlow<State?>(null)

        /** Bumped by every requested stop, so a service instance ending late is not taken for a system stop. */
        private var currentGeneration = 0

        private val _actions = MutableSharedFlow<Action>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val actions = _actions.asSharedFlow()

        val isRunning get() = state.value != null

        /** Starts showing [newState]; the caller must still be in the foreground. */
        fun start(context: Context, newState: State): Boolean {
            state.value = newState
            return try {
                ContextCompat.startForegroundService(context, Intent(context, PlayerBackgroundService::class.java))
                true
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to start background playback" }
                state.value = null
                false
            }
        }

        fun update(newState: State) {
            if (state.value != null) state.value = newState
        }

        fun stop(context: Context) {
            if (state.value == null) return
            currentGeneration++
            state.value = null
            context.stopService(Intent(context, PlayerBackgroundService::class.java))
        }
    }
}
// ANK <--
