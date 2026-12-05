package eu.kanade.tachiyomi.ui.player

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        state.filterNotNull().onEach(::show).launchIn(scope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> _actions.tryEmit(Action.PlayPause)
            ACTION_CLOSE -> {
                // Not running any more: the player closing because of this must not keep itself alive for it
                state.value = null
                _actions.tryEmit(Action.Close)
                stopSelf()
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
            setDeleteIntent(serviceIntent(ACTION_CLOSE, 2))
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
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to keep the player in the background" }
            stopSelf()
        }
    }

    private fun serviceIntent(action: String, requestCode: Int) = PendingIntent.getService(
        this,
        requestCode,
        Intent(this, PlayerBackgroundService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    override fun onDestroy() {
        scope.cancel()
        foreground = false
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

        private val state = MutableStateFlow<State?>(null)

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
            state.value = null
            context.stopService(Intent(context, PlayerBackgroundService::class.java))
        }
    }
}
// ANK <--
