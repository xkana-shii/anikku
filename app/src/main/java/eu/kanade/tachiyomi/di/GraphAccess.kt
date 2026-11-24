package eu.kanade.tachiyomi.di

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import eu.kanade.tachiyomi.App

// ANK -->
/** The application's dependency graph, for classes Android creates and for code that receives a [Context]. */
val Context.appGraph: AppGraph
    get() = (applicationContext as App).graph

/**
 * The application graph for code with no injection point: top-level functions and properties, objects, views
 * and adapters. Prefer constructor injection, [Context.appGraph] or [rememberGraph] where one of them fits.
 */
val applicationGraph: AppGraph
    get() = App.instance.graph

/**
 * A dependency from the application graph, read once and remembered for the composition, like
 * `remember { Injekt.get<T>() }` but checked at compile time.
 */
@Composable
inline fun <T> rememberGraph(crossinline get: AppGraph.() -> T): T {
    val graph = LocalContext.current.appGraph
    return remember(graph) { graph.get() }
}
// ANK <--
