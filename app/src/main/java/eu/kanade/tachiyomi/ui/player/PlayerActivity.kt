/*
 * Copyright 2024 Abdallah Mehiz
 * https://github.com/abdallahmehiz/mpvKt
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * Code is a mix between PlayerActivity from mpvKt and the former
 * PlayerActivity from Aniyomi.
 */

package eu.kanade.tachiyomi.ui.player

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.util.Rational
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat
import animiru.feature.mpvfiles.MpvConfig
import animiru.feature.mpvfiles.MpvConfig.Companion.MPV_DIR
import com.hippo.unifile.UniFile
import eu.kanade.domain.connections.service.ConnectionsPreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.tachiyomi.animesource.model.ChapterType
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SerializableHoster.Companion.serialize
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.data.connections.discord.DiscordRPCService
import eu.kanade.tachiyomi.data.connections.discord.PlayerData
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.torrentServer.service.TorrentServerService
import eu.kanade.tachiyomi.di.appGraph
import eu.kanade.tachiyomi.source.isNsfw
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.torrentServer.TorrentServerApi
import eu.kanade.tachiyomi.torrentServer.TorrentServerUtils
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.player.controls.PlayerControls
import eu.kanade.tachiyomi.ui.player.settings.AdvancedPlayerPreferences
import eu.kanade.tachiyomi.ui.player.settings.AudioPreferences
import eu.kanade.tachiyomi.ui.player.settings.GesturePreferences
import eu.kanade.tachiyomi.ui.player.settings.PlayerPreferences
import eu.kanade.tachiyomi.ui.player.settings.SubtitlePreferences
import eu.kanade.tachiyomi.ui.player.utils.ChapterUtils.Companion.getStringRes
import eu.kanade.tachiyomi.util.system.isTelevision
import eu.kanade.tachiyomi.util.system.powerManager
import eu.kanade.tachiyomi.util.system.resolveTvUiEnabled
import eu.kanade.tachiyomi.util.system.toShareIntent
import eu.kanade.tachiyomi.util.system.toast
import `is`.xyz.mpv.MPV
import `is`.xyz.mpv.MPVNode
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.Constants
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.launchUI
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.UrlUtils
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import uy.kohesive.injekt.api.get
import java.util.Calendar
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.time.Duration.Companion.milliseconds

class PlayerActivity :
    BaseActivity(),
    // ANK -->
    PlayerMediaHolder.Host {
    /** Owns the playback; it outlives this activity while the player plays in the background. */
    private lateinit var holder: PlayerMediaHolder
    internal val viewModel get() = holder.viewModel
    // ANK <--
    private val mpv get() = holder.mpv
    private val player by lazy { AniyomiMPVView(this, null) }
    private val windowInsetsController by lazy { WindowCompat.getInsetsController(window, window.decorView) }
    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private val inputMethodManager by lazy { getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager }

    private var consumedTvKeyDown: Int? = null
    // ANK -->
    private val gesturePreferences: GesturePreferences by lazy { appGraph.gesturePreferences }
    private val uiPreferences: UiPreferences by lazy { appGraph.uiPreferences }
    private val playerPreferences: PlayerPreferences by lazy { appGraph.playerPreferences }
    // ANK <--

    // Cast -->
    val castManager: CastManager by lazy { CastManager(this, appGraph.preferenceStore) }
    // <-- Cast

    private var pipRect: Rect? = null
    val isPipSupportedAndEnabled by lazy {
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
            playerPreferences.enablePip().get()
    }

    private var pipReceiver: BroadcastReceiver? = null

    // ANK -->
    /** Set when this screen is replaced by one for another anime, which needs a fresh player. */
    private var releaseHolderOnDestroy = false

    /** Whether this screen stopped the playback when it was left, so coming back resets the volume. */
    private var leftStopped = false
    // ANK <--

    companion object {
        // ANK -->
        /** The holder's state, for a player whose process the system killed. */
        private const val STATE_PLAYER = "player_state"

        /** Set by the background playback notification: bring the player back without reloading. */
        const val EXTRA_RETURN_FROM_BACKGROUND = "returnFromBackground"
        // ANK <--

        fun newIntent(
            context: Context,
            animeId: Long?,
            episodeId: Long?,
            hostList: List<Hoster>? = null,
            hostIndex: Int? = null,
            vidIndex: Int? = null,
        ): Intent {
            return Intent(context, PlayerActivity::class.java).apply {
                putExtra("animeId", animeId)
                putExtra("episodeId", episodeId)
                hostIndex?.let { putExtra("hostIndex", it) }
                vidIndex?.let { putExtra("vidIndex", it) }
                hostList?.let { putExtra("hostList", it.serialize()) }
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        // ANK -->
        if (intent.getBooleanExtra(EXTRA_RETURN_FROM_BACKGROUND, false)) return

        val animeId = intent.extras?.getLong("animeId") ?: -1
        // Another anime gets a fresh player instead of reusing this one in place: its state must not
        // bleed into the new series. The surface goes with this activity, so the old player is freed
        // once it is destroyed.
        if (animeId != -1L && viewModel.currentAnime.value != null && !holder.isPlaying(animeId)) {
            releaseHolderOnDestroy = true
            holder.stopPlayback()
            setIntent(intent)
            recreate()
            return
        }
        setIntent(intent)
        openIntent(intent)
        // ANK <--
    }

    // ANK -->
    private fun openIntent(intent: Intent) {
        val animeId = intent.extras?.getLong("animeId") ?: -1
        val episodeId = intent.extras?.getLong("episodeId") ?: -1
        val hostList = intent.extras?.getString("hostList") ?: ""
        val hostIndex = intent.extras?.getInt("hostIndex") ?: -1
        val vidIndex = intent.extras?.getInt("vidIndex") ?: -1
        if (animeId == -1L || episodeId == -1L) {
            finish()
            return
        }
        NotificationReceiver.dismissNotification(
            this,
            animeId.hashCode(),
            Notifications.ID_NEW_EPISODES,
        )

        holder.open(animeId, episodeId, hostList, hostIndex, vidIndex)
    }
    // ANK <--

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        registerSecureActivity(this)
        super.onCreate(savedInstanceState)

        // ANK -->
        // A player still playing in the background is picked up again; anything else starts fresh
        val returning = PlayerMediaHolder.current != null
        val requestedAnime = intent.extras?.getLong("animeId") ?: -1L
        if (returning && !intent.getBooleanExtra(EXTRA_RETURN_FROM_BACKGROUND, false) &&
            savedInstanceState == null && requestedAnime != -1L &&
            PlayerMediaHolder.current?.isPlaying(requestedAnime) == false
        ) {
            PlayerMediaHolder.current?.release()
        }
        holder = PlayerMediaHolder.getOrCreate(this, savedInstanceState?.getBundle(STATE_PLAYER))
        holder.attach(this)
        player.init(mpv)
        setupPlayerOrientation()
        // ANK <--

        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            runOnUiThread {
                toast(throwable.message)
            }
            logcat(LogPriority.ERROR, throwable)
            finish()
        }

        // Cast -->
        castManager
        // <-- Cast

        setContent {
            TachiyomiTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { player },
                        modifier = Modifier.onGloballyPositioned {
                            pipRect = run {
                                val boundsInWindow = it.boundsInWindow()
                                Rect(
                                    boundsInWindow.left.toInt(),
                                    boundsInWindow.top.toInt(),
                                    boundsInWindow.right.toInt(),
                                    boundsInWindow.bottom.toInt(),
                                )
                            }
                        },
                    )
                    PlayerControls(
                        viewModel = viewModel,
                        castManager = castManager, // Pass the castManager instance
                        onBackPress = {
                            if (isPipSupportedAndEnabled && viewModel.paused == false &&
                                playerPreferences.pipOnExit().get()
                            ) {
                                enterPictureInPictureMode(createPipParams())
                            } else {
                                // ANK -->
                                leavePlayer()
                                // ANK <--
                            }
                        },
                    )
                }
            }
        }

        // ANK -->
        // Migrate system back gesture handling to OnBackPressedDispatcher
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = backPressed()
            },
        )
        // ANK <--

        // ANK --> A recreated activity, or one reopened from the background notification, finds its episode
        // still playing in the holder; loading it again would restart the stream
        if (viewModel.currentVideo.value == null && !viewModel.isLoadingEpisode.value) {
            openIntent(this.intent)
        } else if (savedInstanceState == null && !intent.getBooleanExtra(EXTRA_RETURN_FROM_BACKGROUND, false)) {
            openIntent(this.intent)
        }
        // ANK <--
    }

    override fun onDestroy() {
        castManager.cleanup()

        // ANK --> The holder owns playback. It outlives this activity for a configuration change and while the
        // background service plays on (the task was swiped away or the system reclaimed the activity); in any other
        // case the player is closing and its native instance is freed now that the surface is gone.
        holder.detach(this)
        val keepPlaying = PlayerLifecycle.keepsPlayingAfterDestroy(
            replacedByAnotherAnime = releaseHolderOnDestroy,
            changingConfigurations = isChangingConfigurations,
            playingInBackground = PlayerBackgroundService.isRunning,
        )
        if (!keepPlaying && holder.host == null) {
            holder.release()
        }
        // ANK <--

        super.onDestroy()
    }

    override fun onPause() {
        viewModel.saveCurrentEpisodeWatchingProgress()

        // Maintain active Cast session
        castManager.maintainCastSessionBackground()

        if (isInPictureInPictureMode) {
            super.onPause()
            return
        }

        // ANK --> Keep playing with a media notification instead of pausing
        if (!isFinishing && !isChangingConfigurations && startBackgroundPlayback()) {
            super.onPause()
            return
        }
        // ANK <--

        // AM (DISCORD) -->
        holder.updateDiscordRPC(exitingPlayer = true)
        // <-- AM (DISCORD)

        // ANK -->
        if (isFinishing) {
            leftStopped = true
            holder.stopPlayback()
        } else if (!isChangingConfigurations) {
            leftStopped = true
            viewModel.pause()
        }
        // ANK <--

        super.onPause()
    }

    override fun onStop() {
        window.attributes.screenBrightness.let {
            if (playerPreferences.rememberPlayerBrightness().get() && it != -1f) {
                playerPreferences.playerBrightnessValue().set(it)
            }
        }

        if (isInPictureInPictureMode && powerManager.isInteractive) {
            viewModel.deletePendingEpisodes()
        }

        super.onStop()
    }

    override fun onUserLeaveHint() {
        if (isPipSupportedAndEnabled && viewModel.paused == false && playerPreferences.pipOnExit().get()) {
            enterPictureInPictureMode()
        }
        super.onUserLeaveHint()
    }

    // ANK -->
    private fun backPressed() {
        // ANK <--
        if (isPipSupportedAndEnabled && viewModel.paused == false && playerPreferences.pipOnExit().get()) {
            if (viewModel.sheetShown.value == Sheets.None &&
                viewModel.panelShown.value == Panels.None &&
                viewModel.dialogShown.value == Dialogs.None
            ) {
                enterPictureInPictureMode()
            }
            // ANK -->
            return
        }

        // Default behavior: finish the activity
        leavePlayer()
    }

    /**
     * Leaves the player for the screen it was opened from. Reopened from the background notification after its task
     * was removed, the player is its task's only screen, and Back would drop the user on the launcher: it opens the
     * anime instead (Animiru PR #206).
     */
    private fun leavePlayer() {
        val animeId = viewModel.currentAnime.value?.id
        if (isTaskRoot && animeId != null) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .setAction(Constants.SHORTCUT_ANIME)
                    .putExtra(Constants.ANIME_EXTRA, animeId)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
        finish()
        // ANK <--
    }

    override fun onStart() {
        super.onStart()
        setPictureInPictureParams(createPipParams())
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LOW_PROFILE
        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
        windowInsetsController.hide(WindowInsetsCompat.Type.navigationBars())
        windowInsetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode = if (playerPreferences.playerFullscreen().get()) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            }
        }

        if (playerPreferences.rememberPlayerBrightness().get()) {
            playerPreferences.playerBrightnessValue().get().let {
                if (it != -1f) viewModel.changeBrightnessTo(it)
            }
        }

        // AM (DISCORD) -->
        holder.updateDiscordRPC(exitingPlayer = false)
        // <-- AM (DISCORD)

        castManager.apply {
            // Register session listener cast
            registerSessionListener()

            // Update current status of cast
            if (castState.value == CastManager.CastState.CONNECTED) {
                updateCastState(CastManager.CastState.CONNECTED)
            }
            // Synchronize initial status with viewmodel
            viewModel.isCasting.value = castState.value == CastManager.CastState.CONNECTED
        }
    }

    override fun onResume() {
        // ANK --> Back in front: the activity plays again. Not in onStart, which a recreation in the background
        // also passes through
        PlayerBackgroundService.stop(this)
        // ANK <--
        // Reconnect cast if it was active
        castManager.apply {
            reconnect()
            registerSessionListener()
        }

        // AM (DISCORD) -->
        holder.updateDiscordRPC(exitingPlayer = false)
        // <-- AM (DISCORD)

        // ANK -->
        if (!leftStopped) {
            super.onResume()
            return
        }
        leftStopped = false
        // ANK <--
        super.onResume()

        viewModel.currentVolume.update {
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).also {
                if (it < viewModel.maxVolume) viewModel.changeMPVVolumeTo(100)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        if (!isInPictureInPictureMode) {
            viewModel.changeVideoAspect(playerPreferences.aspectState().get())
        } else {
            viewModel.hideControls()
        }
        super.onConfigurationChanged(newConfig)
    }

    fun showToast(message: String) {
        runOnUiThread { toast(message) }
    }

    // ANK -->
    // PlayerMediaHolder.Host

    override val isInPictureInPicture: Boolean get() = isInPictureInPictureMode

    override fun onUiEvent(event: PlayerViewModel.Event) {
        when (event) {
            is PlayerViewModel.Event.SavedImage -> onSaveImageResult(event.result)
            is PlayerViewModel.Event.ShareImage -> onShareImageResult(event.uri, event.seconds)
            is PlayerViewModel.Event.SetCoverResult -> onSetAsArtResult(event.result, event.artType)
            is PlayerViewModel.Event.ShowToast -> showToast(stringResource(event.stringResource))
            is PlayerViewModel.Event.ShowToastString -> showToast(event.string)
            is PlayerViewModel.Event.SetStatusBar -> {
                if (event.show) {
                    windowInsetsController.show(WindowInsetsCompat.Type.statusBars())
                } else {
                    windowInsetsController.hide(WindowInsetsCompat.Type.statusBars())
                }
            }
            is PlayerViewModel.Event.SetBrightness -> {
                window.attributes = window.attributes.apply {
                    screenBrightness = event.brightness
                }
            }
            is PlayerViewModel.Event.ChangeVideoAspect -> changeVideoAspect(event.aspect)
            PlayerViewModel.Event.CycleRotations -> cycleRotations()
            is PlayerViewModel.Event.SetKeyboard -> {
                if (event.show) forceShowSoftwareKeyboard() else forceHideSoftwareKeyboard()
            }
            PlayerViewModel.Event.ToggleKeyboard -> toggleShowSoftwareKeyboard()
            // Handled by the holder
            is PlayerViewModel.Event.ChangeEpisode,
            is PlayerViewModel.Event.SetVideo,
            is PlayerViewModel.Event.SetVideoLoadError,
            -> {}
        }
    }

    override fun onPauseChanged(paused: Boolean) {
        if (paused) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onVideoAspectChanged() {
        if (isPipSupportedAndEnabled) createPipParams()
    }

    override fun onFileLoaded() {
        setupPlayerOrientation()
    }

    override fun onMediaButtonPause() {
        // Cast -->
        castManager.apply {
            // Release resources only if not in PIP
            if (!isInPictureInPictureMode) {
                unregisterSessionListener()
            }

            // If you are transmitting, keep an active session
            if (castState.value == CastManager.CastState.CONNECTED) {
                maintainCastSessionBackground()
            }
        }
        // <-- Cast
    }

    override fun close() {
        finishAndRemoveTask()
    }
    // ANK <--

    fun createPipParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val anime = viewModel.currentAnime.value
            val episode = viewModel.currentEpisode.value

            if (anime != null && episode != null) {
                builder.setTitle(anime.title).setSubtitle(episode.name)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val autoEnter = playerPreferences.pipOnExit().get()
            builder.setAutoEnterEnabled(viewModel.paused == false && autoEnter)
            builder.setSeamlessResizeEnabled(viewModel.paused == false && autoEnter)
        }
        builder.setActions(
            createPipActions(
                context = this,
                isPaused = viewModel.paused ?: true,
                replaceWithPrevious = playerPreferences.pipReplaceWithPrevious().get(),
                playlistCount = viewModel.currentPlaylist.value.size,
                playlistPosition = viewModel.getCurrentEpisodeIndex(),
            ),
        )
        builder.setSourceRectHint(pipRect)
        mpv.getPropertyInt("video-params/h")?.let { height ->
            val width = height * player.getVideoOutAspect()!!
            val rational = Rational(height, width.toInt()).toFloat()
            if (rational in 0.42..2.38) builder.setAspectRatio(Rational(width.toInt(), height))
        }
        return builder.build()
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        if (!isInPictureInPictureMode) {
            pipReceiver?.let {
                unregisterReceiver(pipReceiver)
                pipReceiver = null
            }
        } else {
            setPictureInPictureParams(createPipParams())
            viewModel.hideControls()
            viewModel.hideSeekBar()
            viewModel.isBrightnessSliderShown.update { false }
            viewModel.isVolumeSliderShown.update { false }
            viewModel.sheetShown.update { Sheets.None }
            pipReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent == null || intent.action != PIP_INTENTS_FILTER) return
                    when (intent.getIntExtra(PIP_INTENT_ACTION, 0)) {
                        PIP_PAUSE -> viewModel.pause()
                        PIP_PLAY -> viewModel.unpause()
                        PIP_NEXT -> viewModel.changeEpisode(false)
                        PIP_PREVIOUS -> viewModel.changeEpisode(true)
                        PIP_SKIP -> viewModel.seekBy(10)
                    }
                    setPictureInPictureParams(createPipParams())
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(pipReceiver, IntentFilter(PIP_INTENTS_FILTER), RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(pipReceiver, IntentFilter(PIP_INTENTS_FILTER))
            }
        }

        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
    }

    private fun setupPlayerOrientation() {
        if (holder.isExiting) return
        requestedOrientation = when (playerPreferences.defaultPlayerOrientationType().get()) {
            PlayerOrientation.Free -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
            PlayerOrientation.Video -> if ((player.getVideoOutAspect() ?: 0.0) > 1.0) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }

            PlayerOrientation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            PlayerOrientation.ReversePortrait -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
            PlayerOrientation.SensorPortrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            PlayerOrientation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            PlayerOrientation.ReverseLandscape -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
            PlayerOrientation.SensorLandscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val isTvDevice = isTvUiEnabled()
        if (isTvDevice) {
            val modalOverlayShown = viewModel.sheetShown.value != Sheets.None ||
                viewModel.panelShown.value != Panels.None ||
                viewModel.dialogShown.value != Dialogs.None
            val action = tvRemoteAction(
                keyCode = keyCode,
                controlsShown = viewModel.controlsShown.value,
                modalOverlayShown = modalOverlayShown,
            )
            if (action != null) {
                consumedTvKeyDown = keyCode
                when (action) {
                    TvRemoteAction.ShowControls -> viewModel.showControls()
                    TvRemoteAction.SeekBackward -> viewModel.leftSeek()
                    TvRemoteAction.SeekForward -> viewModel.rightSeek()
                    TvRemoteAction.TogglePlayback -> {
                        viewModel.pauseUnpause()
                        viewModel.showControls()
                    }
                    TvRemoteAction.Play -> {
                        viewModel.unpause()
                        viewModel.showControls()
                    }
                    TvRemoteAction.Pause -> {
                        viewModel.pause()
                        viewModel.showControls()
                    }
                    TvRemoteAction.PreviousEpisode -> viewModel.changeEpisode(previous = true)
                    TvRemoteAction.NextEpisode -> viewModel.changeEpisode(previous = false)
                    TvRemoteAction.HideControls -> viewModel.hideControls()
                    TvRemoteAction.Stop -> finishAndRemoveTask()
                }
                return true
            }
            if (isTvNavigationKey(keyCode)) return super.onKeyDown(keyCode, event)
        }
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                viewModel.changeVolumeBy(1)
                viewModel.displayVolumeSlider()
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                viewModel.changeVolumeBy(-1)
                viewModel.displayVolumeSlider()
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> viewModel.leftSeek()
            KeyEvent.KEYCODE_DPAD_RIGHT -> viewModel.rightSeek()
            KeyEvent.KEYCODE_SPACE -> viewModel.pauseUnpause()
            KeyEvent.KEYCODE_MEDIA_STOP -> finishAndRemoveTask()

            KeyEvent.KEYCODE_MEDIA_REWIND -> viewModel.leftSeek()
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> viewModel.rightSeek()

            // other keys should be bound by the user in input.conf ig
            else -> {
                event?.let { player.onKey(it) }
                if (isTvDevice) return super.onKeyDown(keyCode, event)
                super.onKeyDown(keyCode, event)
            }
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (shouldConsumeTvKeyUp(consumedTvKeyDown, keyCode)) {
            consumedTvKeyDown = null
            return true
        }
        if (isTvUiEnabled() && isTvNavigationKey(keyCode)) return super.onKeyUp(keyCode, event)
        if (event != null && player.onKey(event)) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun isTvUiEnabled(): Boolean {
        return resolveTvUiEnabled(uiPreferences.tvUiMode().get(), isTelevision())
    }

    // ANK -->
    /** Switches the player to [episodeId]; the holder does the loading. */
    internal fun changeEpisode(episodeId: Long?, autoPlay: Boolean = false) = holder.changeEpisode(episodeId, autoPlay)

    /** Starts background playback when it is on and something plays; returns whether it did. */
    private fun startBackgroundPlayback(): Boolean {
        if (castManager.castState.value == CastManager.CastState.CONNECTED) return false
        return holder.startBackgroundPlayback(this)
    }
    // ANK <--

    override fun onSaveInstanceState(outState: Bundle) {
        if (!isChangingConfigurations) {
            viewModel.onSaveInstanceStateNonConfigurationChange()
        }
        // ANK -->
        outState.putBundle(STATE_PLAYER, holder.saveState())
        // ANK <--
        super.onSaveInstanceState(outState)
    }

    /**
     * Called from the presenter when a screenshot is ready to be shared. It shows Android's
     * default sharing tool.
     */
    private fun onShareImageResult(uri: Uri, seconds: String) {
        val anime = viewModel.currentAnime.value ?: return
        val episode = viewModel.currentEpisode.value ?: return

        val intent = uri.toShareIntent(
            context = applicationContext,
            message = stringResource(AYMR.strings.share_screenshot_info, anime.title, episode.name, seconds),
        )
        startActivity(intent)
    }

    /**
     * Called from the presenter when a screenshot is saved or fails. It shows a message
     * or logs the event depending on the [result].
     */
    private fun onSaveImageResult(result: PlayerViewModel.SaveImageResult) {
        when (result) {
            is PlayerViewModel.SaveImageResult.Success -> {
                toast(MR.strings.picture_saved)
            }
            is PlayerViewModel.SaveImageResult.Error -> {
                logcat(LogPriority.ERROR, result.error)
            }
        }
    }

    /**
     * Called from the presenter when a screenshot is set as art or fails.
     * It shows a different message depending on the [result].
     */
    private fun onSetAsArtResult(result: SetAsCover, artType: ArtType) {
        toast(
            when (result) {
                SetAsCover.Success ->
                    when (artType) {
                        ArtType.Cover -> MR.strings.cover_updated
                        ArtType.Background -> AYMR.strings.background_updated
                        ArtType.Thumbnail -> AYMR.strings.thumbnail_updated
                    }
                SetAsCover.AddToLibraryFirst -> MR.strings.notification_first_add_to_library
                SetAsCover.Error -> MR.strings.notification_cover_update_failed
            },
        )
    }

    private fun changeVideoAspect(aspect: VideoAspect) {
        var ratio = -1.0
        val pan: Double
        when (aspect) {
            VideoAspect.Crop -> {
                pan = 1.0
            }

            VideoAspect.Fit -> {
                pan = 0.0
                mpv.setPropertyDouble("panscan", 0.0)
            }

            VideoAspect.Stretch -> {
                val dm = DisplayMetrics()
                windowManager.defaultDisplay.getRealMetrics(dm)
                ratio = dm.widthPixels / dm.heightPixels.toDouble()
                pan = 0.0
            }
        }
        viewModel.setAspect(aspect, pan, ratio)
    }

    private fun cycleRotations() {
        requestedOrientation = when (requestedOrientation) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            -> {
                playerPreferences.defaultPlayerOrientationType().set(PlayerOrientation.SensorPortrait)
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }

            else -> {
                playerPreferences.defaultPlayerOrientationType().set(PlayerOrientation.SensorLandscape)
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }

    private fun toggleShowSoftwareKeyboard() {
        if (inputMethodManager.isActive) {
            forceHideSoftwareKeyboard()
        } else {
            forceShowSoftwareKeyboard()
        }
    }

    private fun forceShowSoftwareKeyboard() {
        inputMethodManager.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
    }

    private fun forceHideSoftwareKeyboard() {
        inputMethodManager.toggleSoftInput(InputMethodManager.SHOW_IMPLICIT, 0)
    }
}
