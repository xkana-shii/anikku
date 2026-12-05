package eu.kanade.tachiyomi.ui.player

import android.os.Handler
import android.os.Looper
import `is`.xyz.mpv.MPV
import `is`.xyz.mpv.MPVNode
import logcat.LogPriority

// ANK --> Reports to the playback holder, which outlives the activity, on the main thread
class PlayerObserver(private val holder: PlayerMediaHolder) :
    MPV.EventObserver,
    MPV.LogObserver {

    private val handler = Handler(Looper.getMainLooper())

    override fun eventProperty(property: String) {}

    override fun eventProperty(property: String, value: Long) {}

    override fun eventProperty(property: String, value: Boolean) {
        handler.post { holder.onObserverEvent(property, value) }
    }

    override fun eventProperty(property: String, value: String) {
        handler.post { holder.onObserverEvent(property, value) }
    }

    override fun eventProperty(property: String, value: Double) {
        handler.post { holder.onObserverEvent(property, value) }
    }

    override fun eventProperty(property: String, value: MPVNode) {}

    override fun event(eventId: Int, data: MPVNode) {
        handler.post { holder.onEvent(eventId, data) }
    }
    // ANK <--

    var httpError: String? = null

    override fun logMessage(prefix: String, level: Int, text: String) {
        if (level == MPV.mpvLogLevel.MPV_LOG_LEVEL_ERROR) {
            if (text.startsWith(TRACK_LOAD_FAILURE)) {
                val url = text.removePrefix(TRACK_LOAD_FAILURE).substringBeforeLast(".")
                // ANK -->
                handler.post { holder.onTrackLoadedFailure(url) }
                // ANK <--
            }
        }

        val logPriority = when (level) {
            MPV.mpvLogLevel.MPV_LOG_LEVEL_FATAL, MPV.mpvLogLevel.MPV_LOG_LEVEL_ERROR -> LogPriority.ERROR
            MPV.mpvLogLevel.MPV_LOG_LEVEL_WARN -> LogPriority.WARN
            MPV.mpvLogLevel.MPV_LOG_LEVEL_INFO -> LogPriority.INFO
            else -> LogPriority.VERBOSE
        }
        if (text.contains("HTTP error")) httpError = text.removePrefix("http: ")
        logcat.logcat("mpv/$prefix", logPriority) { text }
    }

    companion object {
        const val TRACK_LOAD_FAILURE = "Can not open external file "
    }
}
