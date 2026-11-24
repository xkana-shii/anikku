package eu.kanade.tachiyomi.ui.webview

import android.content.Context
import androidx.core.net.toUri
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.presentation.util.StateViewModel
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toShareIntent
import eu.kanade.tachiyomi.util.system.toWebViewHeaders
import eu.kanade.tachiyomi.util.system.toast
import logcat.LogPriority
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.api.get

/* ANK --> */ @AssistedInject /* ANK <-- */
class WebViewViewModel(
    // ANK -->
    @Assisted val sourceId: Long?,
    // ANK <--
    private val sourceManager: SourceManager,
    private val network: NetworkHelper,
) : StateViewModel<StatsScreenState>(StatsScreenState.Loading) {
    // ANK -->
    @AssistedFactory
    fun interface Factory {
        fun create(
            @Assisted sourceId: Long?,
        ): WebViewViewModel
    }
    // ANK <--

    var headers = emptyMap<String, String>()

    init {
        sourceId?.let { sourceManager.get(it) as? HttpSource }?.let { source ->
            try {
                // ANK -->
                headers = source.headers.toWebViewHeaders()
                // ANK <--
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to build headers" }
            }
        }
    }

    fun shareWebpage(context: Context, url: String) {
        try {
            context.startActivity(url.toUri().toShareIntent(context, type = "text/plain"))
        } catch (e: Exception) {
            context.toast(e.message)
        }
    }

    fun openInBrowser(context: Context, url: String) {
        context.openInBrowser(url, forceDefaultBrowser = true)
    }

    fun clearCookies(url: String) {
        url.toHttpUrlOrNull()?.let {
            val cleared = network.cookieJar.remove(it)
            logcat { "Cleared $cleared cookies for: $url" }
        }
    }
}
