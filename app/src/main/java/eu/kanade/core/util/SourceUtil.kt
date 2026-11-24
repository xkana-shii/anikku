package eu.kanade.core.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import eu.kanade.tachiyomi.di.rememberGraph
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.api.get

@Composable
fun ifSourcesLoaded(): Boolean {
    return rememberGraph { sourceManager.isInitialized }.collectAsState().value
}
