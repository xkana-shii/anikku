package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.models.SyncSettings
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// ANK -->
class SyncYomiListHeadersTest {

    private val features = setOf("known-fields", "tracker-unlinks")

    private fun headers(settings: SyncSettings = SyncSettings()) = listHeaders(features, settings, listOf(3, 1, 2)).toMap()

    private fun fields(settings: SyncSettings = SyncSettings()) =
        headers(settings).getValue("X-Sync-Known-Fields").removePrefix("manga=").split(',').map(String::toInt)

    @Test
    fun `declares every entry field the server reads, with categories and tracking`() {
        // The server rejects a list without the fields it keys and versions by
        fields().shouldContainAll(1, 2, 106, 109, 17, 18)
        headers()["X-Sync-Known-Trackers"] shouldBe "1,2,3"
    }

    @Test
    fun `leaves out the sections the user does not sync, so the server keeps them`() {
        val settings = SyncSettings(categories = false, tracking = false)

        fields(settings) shouldNotContain 17
        fields(settings) shouldNotContain 18
        fields(settings) shouldContain 100
        headers(settings)["X-Sync-Known-Trackers"] shouldBe null
    }

    @Test
    fun `an older server gets no declaration`() {
        listHeaders(setOf("items", "parts"), SyncSettings(), listOf(1)) shouldBe emptyList()
    }
}
// ANK <--
