package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.sync.SettingsItems
import eu.kanade.tachiyomi.data.sync.SettingsRecord
import eu.kanade.tachiyomi.data.sync.deletionPlan
import eu.kanade.tachiyomi.data.sync.fingerprints
import eu.kanade.tachiyomi.data.sync.settingsUpload
import eu.kanade.tachiyomi.data.sync.settledSettings
import eu.kanade.tachiyomi.data.sync.syncyomi.SyncYomiBackup
import eu.kanade.tachiyomi.data.sync.syncyomi.SyncYomiRequestBody
import eu.kanade.tachiyomi.data.sync.syncyomi.SyncYomiTransport
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File
import java.util.UUID

/**
 * ANK: runs the app's own SyncYomi encoding and settings logic against a real, unmodified SyncYomi server, as
 * two devices sharing one library. Opt-in: set ANIKKU_LIVE_TESTS=true, ANIKKU_SYNC_HOST and ANIKKU_SYNC_KEY_FILE
 * (a file holding a throwaway API key). Never point it at a library in use.
 */
@OptIn(ExperimentalSerializationApi::class)
class SyncYomiLiveTest {

    private val protoBuf = ProtoBuf
    private val http = OkHttpClient()
    private lateinit var host: String
    private lateinit var key: String
    private lateinit var features: Set<String>
    private val run = UUID.randomUUID().toString().take(8)

    @BeforeEach
    fun setUp() {
        assumeTrue(System.getenv("ANIKKU_LIVE_TESTS") == "true")
        host = System.getenv("ANIKKU_SYNC_HOST").orEmpty().trimEnd('/')
        key = System.getenv("ANIKKU_SYNC_KEY_FILE")?.let { File(it).readText().trim() }.orEmpty()
        assumeTrue(host.isNotEmpty() && key.isNotEmpty())
        val capabilities = http.newCall(request("/api/sync/v2/capabilities").get().build()).execute().use {
            Json.parseToJsonElement(it.body.string()).jsonObject
        }
        features = capabilities["features"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet()
    }

    private fun request(path: String, device: String = "phone") = Request.Builder()
        .url(host + path)
        .header("X-API-Token", key)
        .header("X-Device-ID", "anikku-live-$device-$run")
        .header("X-App-Name", SYNC_APP_NAME)

    private class Answer(val remote: SyncYomiBackup, val cursor: Long, val changed: Boolean)

    private inner class Device(val name: String, val settings: SyncSettings = SyncSettings()) {
        var cursor = 0L

        fun merge(backup: Backup = Backup(), full: Boolean = cursor == 0L): Answer {
            val upload = SyncYomiTransport.encode(backup, emptyMap(), customInfoIncluded = true)
            val builder = request("/api/sync/v2/merge", name)
                .header("X-Sync-Cursor", cursor.toString())
                .header("X-Sync-Full", full.toString())
                .header("Content-Encoding", "gzip")
            listHeaders(features, settings, emptyList()).forEach { (n, v) -> builder.header(n, v) }
            return http.newCall(builder.post(SyncYomiRequestBody(upload, protoBuf, gzip = true)).build()).execute().use {
                check(it.isSuccessful) { "merge ${it.code}: ${it.body.string().take(300)}" }
                Answer(
                    remote = protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), it.body.bytes()),
                    cursor = it.header("X-Sync-Cursor")!!.toLong(),
                    changed = it.header("X-Sync-Changed")?.toBoolean() ?: true,
                ).also { answer -> cursor = answer.cursor }
            }
        }

        fun delete(kind: String, key: String) {
            val body = """{"items":[{"kind":"$kind","key":"$key"}]}""".toRequestBody()
            http.newCall(request("/api/sync/v2/deletions", name).header("Content-Type", "application/json").post(body).build())
                .execute().use { check(it.isSuccessful) { "deletions ${it.code}" } }
        }
    }

    private fun pref(key: String, value: String) = BackupPreference(key, StringPreferenceValue(value))

    private fun SyncYomiBackup.value(key: String) =
        (backupPreferences.firstOrNull { it.key == key }?.value as? StringPreferenceValue)?.value

    @Test
    fun `the server keeps a newer setting when a stale device sends only its changes`() {
        val theme = "live_theme_$run"
        val phone = Device("phone")
        val tv = Device("tv")
        phone.merge(Backup(backupPreferences = listOf(pref(theme, "light"))))
        val tvFirst = tv.merge()
        tvFirst.remote.value(theme) shouldBe "light"

        // The TV records what it agreed on, from its first full answer
        val covers = setOf("appSettings")
        val tvLocal = SettingsItems(preferences = listOf(pref(theme, "light")))
        val answered = SettingsItems(preferences = tvFirst.remote.backupPreferences).fingerprints(protoBuf)
        val record: SettingsRecord = settledSettings(null, covers, emptyMap(), answered, answered, tvLocal.fingerprints(protoBuf), true)

        phone.merge(Backup(backupPreferences = listOf(pref(theme, "dark"))))

        // The TV still holds the old value; its upload leaves the unchanged setting out
        val upload = settingsUpload(tvLocal, record.fingerprints, protoBuf)
        upload.items.preferences.map { it.key }.contains(theme) shouldBe false
        val tvDelta = tv.merge(Backup(backupPreferences = upload.items.preferences))
        tvDelta.remote.value(theme) shouldBe "dark"

        Device("check").merge(full = true).remote.value(theme) shouldBe "dark"
    }

    @Test
    fun `a stale device sending every setting overwrites the newer one, as the fix assumes`() {
        val theme = "live_theme_old_$run"
        val phone = Device("phone")
        val tv = Device("tv")
        phone.merge(Backup(backupPreferences = listOf(pref(theme, "light"))))
        tv.merge()
        phone.merge(Backup(backupPreferences = listOf(pref(theme, "dark"))))
        tv.merge(Backup(backupPreferences = listOf(pref(theme, "light"))))

        Device("check").merge(full = true).remote.value(theme) shouldBe "light"
    }

    @Test
    fun `a device that does not sync categories leaves an entry's categories on the server`() {
        ("keeps-unstated-lists" in features) shouldBe true
        val url = "/live/$run"
        val category = BackupCategory(name = "Live $run", order = 1, uid = 7_000_000L + run.hashCode().toLong().and(0xffff))
        val phone = Device("phone")
        phone.merge(
            Backup(
                backupManga = listOf(BackupManga(source = 1, url = url, title = "Live", favorite = true, categories = listOf(1), version = 1)),
                backupCategories = listOf(category),
            ),
        )
        val tv = Device("tv", SyncSettings(categories = false))
        tv.merge()
        tv.merge(
            Backup(backupManga = listOf(BackupManga(source = 1, url = url, title = "Live renamed", favorite = true, version = 2))),
        )

        val entry = Device("check").merge(full = true).remote.backupManga.first { it.url == url }
        entry.title shouldBe "Live renamed"
        entry.categories.shouldNotBeEmpty()
    }

    @Test
    fun `an answer may carry only a category deletion, and the client reads it`() {
        val uid = 8_000_000L + run.hashCode().toLong().and(0xffff)
        val phone = Device("phone")
        val tv = Device("tv")
        phone.merge(Backup(backupCategories = listOf(BackupCategory(name = "Gone $run", order = 5, uid = uid))))
        tv.merge()

        phone.delete("category", "uid:$uid")
        val answer = tv.merge()

        answer.remote.deletions.none { it.kind == "chapter" || it.kind == "history" } shouldBe true
        deletionPlan(answer.remote.deletions).categoryUids shouldContain uid
    }

    @Test
    fun `a sync with nothing new reports no change`() {
        val tv = Device("tv")
        tv.merge()
        tv.merge()
        tv.merge().changed shouldBe false
    }
}
