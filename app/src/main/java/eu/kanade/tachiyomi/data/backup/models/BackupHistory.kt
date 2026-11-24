package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import tachiyomi.domain.history.model.History
import java.util.Date

@Serializable
data class BackupHistory(
    @ProtoNumber(1) var url: String,
    @ProtoNumber(2) var lastRead: Long,
    @ProtoNumber(3) var readDuration: Long = 0,
) {
    fun getHistoryImpl(): History {
        return History.create().copy(
            readAt = Date(lastRead),
            readDuration = readDuration,
        )
    }
}

// ANK -->
/** One episode's history combined from every copy a backup holds for it. */
data class MergedBackupHistory(val readAt: Long, val readDuration: Long)

/**
 * Groups history by episode URL. A backup holds one entry per copy of a duplicated episode: the latest watch
 * date wins and watch times add up (Mihon 553762fae).
 */
fun List<BackupHistory>.mergeByEpisode(): Map<String, MergedBackupHistory> =
    groupBy { it.url }.mapValues { (_, copies) ->
        MergedBackupHistory(
            readAt = copies.maxOf { it.lastRead },
            readDuration = copies.sumOf { it.readDuration },
        )
    }
// ANK <--
