package eu.kanade.tachiyomi.data.sync

import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.maps.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Test

// ANK -->
@OptIn(ExperimentalSerializationApi::class)
class SyncedSettingsTest {

    private val protoBuf = ProtoBuf
    private val covers = setOf("appSettings")

    /** A SyncYomi v2 server for app preferences: per key, the last upload wins; answers list what is newer. */
    private class Server {
        val values = mutableMapOf<String, String>()
        private val seqOf = mutableMapOf<String, Long>()
        private var seq = 0L

        fun merge(upload: List<BackupPreference>, cursor: Long, full: Boolean): Pair<List<BackupPreference>, Long> {
            upload.forEach { pref ->
                val value = (pref.value as StringPreferenceValue).value
                if (values[pref.key] != value) {
                    values[pref.key] = value
                    seqOf[pref.key] = ++seq
                }
            }
            val answer = values.filterKeys { full || seqOf.getValue(it) > cursor }
                .map { (key, value) -> BackupPreference(key, StringPreferenceValue(value)) }
            return answer to seq
        }
    }

    private inner class Device {
        val prefs = mutableMapOf<String, String>()
        var record: SettingsRecord? = null
        var cursor = 0L

        private fun settings() = SettingsItems(preferences = prefs.map { BackupPreference(it.key, StringPreferenceValue(it.value)) })

        /** [interrupt] loses the answer after the server merged; [duringRestore] edits while the answer is applied. */
        fun sync(server: Server, interrupt: Boolean = false, duringRestore: (() -> Unit)? = null) {
            val full = record.fingerprintsFor(covers) == null
            val before = settings()
            val upload = settingsUpload(before, record.fingerprintsFor(covers), protoBuf)
            val (answer, newCursor) = server.merge(upload.items.preferences, cursor, full)
            if (interrupt) return
            answer.forEach { prefs[it.key] = (it.value as StringPreferenceValue).value }
            duringRestore?.invoke()
            record = settledSettings(
                stored = record,
                covers = covers,
                sent = upload.sent,
                answered = SettingsItems(preferences = answer).fingerprints(protoBuf),
                before = before.fingerprints(protoBuf),
                after = settings().fingerprints(protoBuf),
                answerIsFull = full,
            )
            cursor = newCursor
        }
    }

    @Test
    fun `a stale device does not overwrite a newer setting`() {
        val server = Server()
        val phone = Device().apply { prefs["theme"] = "light" }
        val tv = Device()
        repeat(2) { phone.sync(server) }
        tv.sync(server)
        tv.prefs["theme"] shouldBe "light"

        phone.prefs["theme"] = "dark"
        phone.sync(server)
        tv.sync(server)

        server.values["theme"] shouldBe "dark"
        tv.prefs["theme"] shouldBe "dark"
    }

    @Test
    fun `devices changing different settings keep both`() {
        val server = Server()
        val phone = Device().apply { prefs += mapOf("theme" to "light", "sort" to "title") }
        val tv = Device()
        repeat(2) { phone.sync(server) }
        tv.sync(server)

        phone.prefs["theme"] = "dark"
        tv.prefs["sort"] = "date"
        phone.sync(server)
        tv.sync(server)
        phone.sync(server)

        server.values shouldContainExactly mapOf("theme" to "dark", "sort" to "date")
        phone.prefs shouldContainExactly server.values
        tv.prefs shouldContainExactly server.values
    }

    @Test
    fun `a device without a record adopts the server before uploading`() {
        val server = Server()
        val phone = Device().apply { prefs["theme"] = "dark" }
        repeat(2) { phone.sync(server) }
        val tv = Device().apply { prefs["theme"] = "light" }

        tv.sync(server)

        server.values["theme"] shouldBe "dark"
        tv.prefs["theme"] shouldBe "dark"
    }

    @Test
    fun `a change survives a sync whose answer was lost`() {
        val server = Server()
        val phone = Device().apply { prefs["theme"] = "light" }
        repeat(2) { phone.sync(server) }

        phone.prefs["theme"] = "dark"
        phone.sync(server, interrupt = true)
        val other = Device()
        other.sync(server)
        other.prefs["theme"] = "amoled"
        other.sync(server)
        phone.sync(server)

        // The lost answer settled nothing, so the phone sends its change again: the last upload wins
        server.values["theme"] shouldBe "dark"
        phone.prefs["theme"] shouldBe "dark"
    }

    @Test
    fun `a change made while the answer is restored goes with the next sync`() {
        val server = Server()
        val phone = Device().apply { prefs["theme"] = "light" }
        val tv = Device()
        repeat(2) { phone.sync(server) }
        tv.sync(server)
        phone.prefs["theme"] = "dark"
        phone.sync(server)

        tv.sync(server) { tv.prefs["theme"] = "amoled" }
        tv.sync(server)

        server.values["theme"] shouldBe "amoled"
    }

    @Test
    fun `nothing is uploaded when nothing changed`() {
        val server = Server()
        val phone = Device().apply { prefs += mapOf("theme" to "light", "sort" to "title") }
        repeat(2) { phone.sync(server) }

        settingsUpload(
            SettingsItems(preferences = phone.prefs.map { BackupPreference(it.key, StringPreferenceValue(it.value)) }),
            phone.record.fingerprintsFor(covers),
            protoBuf,
        ).items.preferences.shouldBeEmpty()
    }

    @Test
    fun `a record made for other sections counts as none`() {
        val record = SettingsRecord(setOf("appSettings"), emptyMap())
        record.fingerprintsFor(setOf("appSettings", "sourceSettings")) shouldBe null
    }

    @Test
    fun `the order of a string set is not a change`() {
        val a = SettingsItems(preferences = listOf(BackupPreference("k", StringSetPreferenceValue(linkedSetOf("1", "2")))))
        val b = SettingsItems(preferences = listOf(BackupPreference("k", StringSetPreferenceValue(linkedSetOf("2", "1")))))
        a.fingerprints(protoBuf) shouldBe b.fingerprints(protoBuf)
    }

    @Test
    fun `the record survives being stored`() {
        val fingerprints = mapOf(SettingId(SETTING_SOURCE_PREF, "123/a;b") to "x")
        decodeSettingEntries(fingerprints.encodeSettingEntries()) shouldContainExactly fingerprints
    }
}
// ANK <--
