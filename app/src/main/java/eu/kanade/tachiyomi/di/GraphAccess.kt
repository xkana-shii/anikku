package eu.kanade.tachiyomi.di

import android.content.Context
import eu.kanade.tachiyomi.App

// ANK -->
/** The application's dependency graph, for classes Android creates and for code that receives a [Context]. */
val Context.appGraph: AppGraph
    get() = (applicationContext as App).graph
// ANK <--
