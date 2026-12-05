package eu.kanade.tachiyomi.data.sync.syncyomi

import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import eu.kanade.tachiyomi.data.backup.models.BackupSavedSearch
import eu.kanade.tachiyomi.data.sync.deletionPlan
import eu.kanade.tachiyomi.data.sync.service.parseFeatures
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Test

// ANK -->
class FeedSyncItemsTest {

    private val protoBuf = ProtoBuf
    private val now = 1_800_000_000L

    private val popular = BackupFeed(source = 7, global = true)
    private val search = BackupFeed(
        source = 7,
        global = false,
        savedSearch = BackupSavedSearch(name = "Isekai", query = "isekai", filterList = "[]", source = 7),
    )

    @Test
    fun `keys name the source, the scope and the saved search`() {
        FeedSyncItems.key(popular) shouldBe "1|7|-"
        FeedSyncItems.key(search) shouldBe "0|7|+Isekai"
        FeedSyncItems.isSendable("0|7|+" + "x".repeat(2000)) shouldBe false
    }

    @Test
    fun `an unchanged feed keeps its version, a changed or re-created one gets a higher one`() {
        val first = FeedSyncItems.outgoing(protoBuf, listOf(popular, search), emptyMap(), now)
        first.map { it.item.version } shouldBe listOf(now, now)
        val states = first.associate { it.item.key to it.state }

        val again = FeedSyncItems.outgoing(protoBuf, listOf(popular, search), states, now + 50)
        again.map { it.item.version to it.item.modifiedAt } shouldBe listOf(now to now, now to now)

        val edited = search.copy(savedSearch = search.savedSearch!!.copy(query = "isekai 2"))
        FeedSyncItems.outgoing(protoBuf, listOf(edited), states, now + 60).single().item.version shouldBe now + 60

        // Deleted here, then added again within the same second: still above the tombstone
        val deleted = states.mapValues { (_, state) -> state.copy(deleted = true) }
        FeedSyncItems.outgoing(protoBuf, listOf(popular), deleted, now).single().item.version shouldBe now + 1
    }

    @Test
    fun `a received item decodes only when its key matches its payload`() {
        val item = FeedSyncItems.outgoing(protoBuf, listOf(search), emptyMap(), now).single().item

        FeedSyncItems.decode(protoBuf, item) shouldBe search
        FeedSyncItems.decode(protoBuf, item.copy(key = "1|7|-")) shouldBe null
        FeedSyncItems.decode(protoBuf, item.copy(payload = byteArrayOf(0x7f))) shouldBe null
    }

    @Test
    fun `items travel in the SyncYomi band and only to a server that lists them`() {
        val item = FeedSyncItems.outgoing(protoBuf, listOf(popular), emptyMap(), now).single().item
        val bytes = protoBuf.encodeToByteArray(SyncYomiBackup.serializer(), SyncYomiBackup(items = listOf(item)))
        // field 11001, length-delimited
        bytes.take(3) shouldBe listOf(0xCA.toByte(), 0xAF.toByte(), 0x05)
        protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), bytes).items.single().key shouldBe "1|7|-"

        val json = Json
        parseFeatures(json, """{"version":2,"features":["parts","items"]}""") shouldBe setOf("parts", "items")
        parseFeatures(json, """{"version":2,"features":["parts"]}""") shouldBe setOf("parts")
        parseFeatures(json, "not json") shouldBe emptySet()
    }

    @Test
    fun `a feed tombstone is planned by its key`() {
        deletionPlan(listOf(BackupDeletedItem(kind = FeedSyncItems.KIND, key = "0|7|+Isekai"))).feeds shouldBe
            listOf("0|7|+Isekai")
    }
}
// ANK <--
