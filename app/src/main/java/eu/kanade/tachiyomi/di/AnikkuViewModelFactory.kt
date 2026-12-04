package eu.kanade.tachiyomi.di

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlin.reflect.KClass

// ANK -->
/**
 * Creates ViewModels contributed to the graph with `@ContributesIntoMap` and `@ClassKey`. Each Navigation 3 entry
 * (or tab, or sheet screen) owns its `ViewModelStore`, cleared when the screen leaves the back stack.
 */
@Inject
@SingleIn(AppScope::class)
class AnikkuViewModelFactory(
    private val providers: Map<KClass<*>, () -> ViewModel>,
) : ViewModelProvider.Factory {

    override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T {
        val provider = providers[modelClass]
            ?: error("${modelClass.qualifiedName} is not contributed to the graph")
        @Suppress("UNCHECKED_CAST")
        return provider() as T
    }
}

val LocalViewModelFactory = staticCompositionLocalOf<ViewModelProvider.Factory> {
    error("No ViewModel factory provided")
}

/** A ViewModel created by the graph and scoped to the current screen. */
@Composable
inline fun <reified VM : ViewModel> graphViewModel(): VM = viewModel(factory = LocalViewModelFactory.current)

/**
 * A ViewModel that takes screen arguments, created by its assisted factory and scoped to the current screen.
 * [create] runs only when the screen's store has no instance yet, like `viewModel { }`.
 */
@Composable
inline fun <reified VM : ViewModel> assistedViewModel(crossinline create: ViewModelFactories.() -> VM): VM {
    val factories: ViewModelFactories = LocalContext.current.appGraph
    return viewModel { factories.create() }
}
// ANK <--
