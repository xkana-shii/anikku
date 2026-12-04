package eu.kanade.tachiyomi.data.download

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.download.OrphanedDownloadScanner.OrphanedDownload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

// ANK -->
/**
 * The app's one orphaned-download scan (Komi-kun #93), so it outlives the screen that started it.
 * Process death drops it; the next [start] begins again.
 */
@Inject
@SingleIn(AppScope::class)
class OrphanedDownloadScanManager(
    private val scanner: OrphanedDownloadScanner,
) {

    sealed interface State {
        data object Idle : State
        data class Running(val scanned: Int, val total: Int) : State
        data class Ready(val items: List<OrphanedDownload>) : State
        data class Failed(val message: String? = null) : State

        /** Stopped by the user; nothing restarts it on its own. */
        data object Stopped : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null

    // Bumped by every start and cancel so a superseded walk never publishes over its successor
    @Volatile
    private var generation = 0

    @Synchronized
    fun start() {
        if (job?.isActive == true) return
        val run = ++generation
        _state.value = State.Running(0, 0)
        job = scope.launch { scan(run) }
    }

    @Synchronized
    fun cancel() {
        val wasRunning = job?.isActive == true
        generation++
        job?.cancel()
        job = null
        if (wasRunning) _state.value = State.Stopped
    }

    /** Drops [deleted] from the last results after the screen deleted them. */
    @Synchronized
    fun removeFromResults(deleted: Collection<String>) {
        val ready = _state.value as? State.Ready ?: return
        _state.value = State.Ready(ready.items.filterNot { it.relativePath in deleted })
    }

    private suspend fun scan(run: Int) {
        fun publish(state: State) {
            if (generation == run) _state.value = state
        }
        try {
            val items = scanner.scan { scanned, total -> publish(State.Running(scanned, total)) }
            publish(State.Ready(items))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to scan for orphaned downloads" }
            publish(State.Failed(e.message))
        }
    }
}
// ANK <--
