package eu.kanade.presentation.util

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingCommand
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

// ANK -->
/**
 * AndroidX replacement for Voyager's `StateScreenModel`. Voyager gives every screen its own
 * `ViewModelStore` and clears it when the screen leaves the back stack, so the lifetime is unchanged.
 */
abstract class StateViewModel<S>(initialState: S) : ViewModel() {

    protected val mutableState: MutableStateFlow<S> = MutableStateFlow(initialState)

    val state: StateFlow<S> = mutableState.asStateFlow()

    /**
     * Screens showing this model. A subscriber count of [state] cannot be used because data collectors
     * commonly read [state] themselves and would keep themselves running.
     */
    private val activeScreens = MutableStateFlow(0)

    internal fun onScreenStarted() = activeScreens.update { it + 1 }

    internal fun onScreenStopped() = activeScreens.update { it - 1 }

    /**
     * Runs [block] only while a screen using [collectStateWithLifecycle] is started. It is cancelled
     * [ACTIVE_TIMEOUT_MILLIS] after the last screen stops, so a configuration change does not restart it.
     * Work that must finish regardless of the UI does not belong here.
     */
    protected fun launchWhileActive(
        context: CoroutineContext = EmptyCoroutineContext,
        block: suspend CoroutineScope.() -> Unit,
    ): Job = viewModelScope.launch(context) {
        SharingStarted.WhileSubscribed(ACTIVE_TIMEOUT_MILLIS)
            .command(activeScreens)
            .distinctUntilChanged()
            .collectLatest { command ->
                if (command == SharingCommand.START) {
                    coroutineScope { block() }
                }
            }
    }

    companion object {
        const val ACTIVE_TIMEOUT_MILLIS = 5_000L
    }
}

/**
 * Collects [StateViewModel.state] while the screen is started and marks the model as active, which
 * is what runs its [StateViewModel.launchWhileActive] collectors.
 */
@Composable
fun <S> StateViewModel<S>.collectStateWithLifecycle(): State<S> {
    // Voyager's screen lifecycle does not stop with the app, so follow the activity. Leaving the
    // composition covers hidden tabs and screens further down the back stack.
    val lifecycleOwner = LocalActivity.current as? LifecycleOwner ?: LocalLifecycleOwner.current
    LifecycleStartEffect(this, lifecycleOwner = lifecycleOwner) {
        onScreenStarted()
        onStopOrDispose { onScreenStopped() }
    }
    return state.collectAsStateWithLifecycle(lifecycleOwner = lifecycleOwner)
}
// ANK <--
