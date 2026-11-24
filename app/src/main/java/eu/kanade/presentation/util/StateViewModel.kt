package eu.kanade.presentation.util

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// ANK -->
/**
 * AndroidX replacement for Voyager's `StateScreenModel`. Voyager gives every screen its own
 * `ViewModelStore` and clears it when the screen leaves the back stack, so the lifetime is unchanged.
 */
abstract class StateViewModel<S>(initialState: S) : ViewModel() {

    protected val mutableState: MutableStateFlow<S> = MutableStateFlow(initialState)

    val state: StateFlow<S> = mutableState.asStateFlow()
}
// ANK <--
