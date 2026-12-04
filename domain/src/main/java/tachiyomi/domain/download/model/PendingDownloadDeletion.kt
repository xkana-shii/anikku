package tachiyomi.domain.download.model

import kotlin.time.Instant

// ANK -->
/**
 * A downloaded episode a persistent filter hides, queued since [firstHiddenAt] (Komi-kun #113).
 * [chapterUrl] identifies the episode in case its id was reused.
 */
data class PendingDownloadDeletion(
    val chapterId: Long,
    val mangaId: Long,
    val firstHiddenAt: Instant,
    val chapterUrl: String,
)
// ANK <--
