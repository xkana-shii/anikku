package eu.kanade.tachiyomi.animesource.model

import fi.iki.elonen.NanoHTTPD
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

// ANK -->
/**
 * A local server an extension can hand out for its videos (Aniyomi #2348, extensions-lib 17).
 * Videos that need it point at [PLACEHOLDER_URL]; the app starts the server and swaps in its port.
 */
open class HttpServer : NanoHTTPD(0) {
    val url: String
        get() = "http://localhost:$listeningPort"

    @Volatile
    private var isRunning = false

    fun isRunning(): Boolean {
        return isRunning
    }

    override fun start() {
        try {
            super.start()
            isRunning = true
        } catch (e: Exception) {
            logcat(LogPriority.DEBUG, e) { "Failed to start http server" }
        }
    }

    override fun stop() {
        super.stop()
        isRunning = false
    }

    companion object {
        const val PLACEHOLDER_URL = "http://localhost:1"
    }
}
// ANK <--
