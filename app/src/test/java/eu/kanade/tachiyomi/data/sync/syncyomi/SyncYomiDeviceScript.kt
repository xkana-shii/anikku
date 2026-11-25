package eu.kanade.tachiyomi.data.sync.syncyomi

import eu.kanade.tachiyomi.data.sync.service.DeletionItem
import eu.kanade.tachiyomi.data.sync.service.DeletionRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.File

// ANK -->
/**
 * A second device for testing the app against a local SyncYomi server by hand. Skipped unless
 * `SYNCYOMI_SCRIPT` names an action:
 * - `summary`: writes the server library to `SYNCYOMI_OUT`
 * - `watch`: watches the first unwatched episode of `SYNCYOMI_ENTRY` (a URL) further on this device
 * - `rename-category`: renames the category `SYNCYOMI_CATEGORY` to `SYNCYOMI_NAME`
 * - `remove-history`: removes the history of `SYNCYOMI_ENTRY`'s first watched episode now
 * `SYNCYOMI_TEST_URL` and `SYNCYOMI_KEY` (an API key) name the server and account.
 */
@EnabledIfEnvironmentVariable(named = "SYNCYOMI_SCRIPT", matches = ".+")
class SyncYomiDeviceScript {

    private val host = System.getenv("SYNCYOMI_TEST_URL").trimEnd('/')
    private val apiKey = System.getenv("SYNCYOMI_KEY")
    private val client = OkHttpClient()
    private val protoBuf = ProtoBuf
    private val headers = Headers.Builder()
        .add("X-API-Token", apiKey)
        .add("X-Device-ID", "device-b-script")
        .add("X-Device-Name", "device B")

    @Test
    fun run() {
        when (val action = System.getenv("SYNCYOMI_SCRIPT")) {
            "summary" -> File(System.getenv("SYNCYOMI_OUT")).writeText(summary(snapshot()))
            "watch" -> watch(System.getenv("SYNCYOMI_ENTRY"))
            "rename-category" -> renameCategory(System.getenv("SYNCYOMI_CATEGORY"), System.getenv("SYNCYOMI_NAME"))
            "remove-history" -> removeHistory(System.getenv("SYNCYOMI_ENTRY"))
            else -> error("Unknown action $action")
        }
    }

    private fun snapshot(): SyncYomiBackup {
        val request = Request.Builder().url("$host/api/sync/v2/snapshot").headers(headers.build()).get().build()
        return client.newCall(request).execute().use {
            check(it.code == 200) { "snapshot ${it.code}" }
            protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), it.body.bytes())
        }
    }

    private fun merge(remote: SyncYomiBackup) {
        val request = Request.Builder().url("$host/api/sync/v2/merge")
            .headers(headers.add("X-Sync-Cursor", "0").add("X-Sync-Full", "false").add("Content-Encoding", "gzip").build())
            .post(SyncYomiRequestBody(remote, protoBuf))
            .build()
        client.newCall(request).execute().use { check(it.code == 200) { "merge ${it.code} ${it.body.string()}" } }
    }

    private fun summary(remote: SyncYomiBackup): String = buildString {
        appendLine("kind=${SyncYomiTransport.classify(remote)} marker=${remote.library}")
        remote.backupCategories.sortedBy { it.order }.forEach {
            appendLine("category ${it.name} uid=${it.uid} order=${it.order} version=${it.version}")
        }
        remote.backupManga.sortedBy { it.url }.forEach { entry ->
            appendLine(
                "entry ${entry.url} kind=${entry.syncKind} favorite=${entry.favorite} version=${entry.version} " +
                    "categories=${entry.categories} parent=${entry.parentUrl} season=${entry.seasonNumber} " +
                    "custom=${entry.customTitle} notes=${entry.notes} tracks=${entry.tracking.size}",
            )
            entry.episodes.sortedBy { it.url }.forEach {
                appendLine("  episode ${it.url} seen=${it.seen} at=${it.lastSecondSeen}/${it.totalSeconds} version=${it.version} filler=${it.fillermark} bookmark=${it.bookmark}")
            }
            entry.history.sortedBy { it.url }.forEach { appendLine("  history ${it.url} lastRead=${it.lastRead}") }
        }
        remote.deletions.forEach { appendLine("deletion ${it.kind} ${it.key} at=${it.at}") }
    }

    private fun watch(url: String) {
        val now = System.currentTimeMillis() / 1000
        val entry = snapshot().backupManga.single { it.url == url }
        val episode = entry.episodes.sortedBy { it.sourceOrder }.first { !it.seen }
        episode.seen = true
        episode.lastSecondSeen = episode.totalSeconds
        episode.version += 1
        episode.lastModifiedAt = now
        merge(SyncYomiBackup(backupManga = listOf(entry.copy(episodes = listOf(episode), history = emptyList()))))
    }

    private fun renameCategory(name: String, newName: String) {
        val remote = snapshot()
        val category = remote.backupCategories.single { it.name == name }
        category.name = newName
        category.version += 1
        category.lastModifiedAt = System.currentTimeMillis() / 1000
        merge(SyncYomiBackup(backupCategories = listOf(category)))
    }

    private fun removeHistory(url: String) {
        val entry = snapshot().backupManga.single { it.url == url }
        val history = entry.history.maxBy { it.lastRead }
        val key = "${entry.source}|${entry.url}\u001f${history.url}"
        val body = Json.encodeToString(
            DeletionRequest.serializer(),
            DeletionRequest(items = listOf(DeletionItem("history", key, at = System.currentTimeMillis() / 1000))),
        ).toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("$host/api/sync/v2/deletions").headers(headers.build()).post(body).build()
        client.newCall(request).execute().use { check(it.code == 200) }
    }
}
// ANK <--
