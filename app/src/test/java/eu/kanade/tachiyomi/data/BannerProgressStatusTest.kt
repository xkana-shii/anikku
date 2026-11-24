package eu.kanade.tachiyomi.data

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class BannerProgressStatusTest {

    // Workers' stop() helpers call these from plain functions, so they must not need a coroutine
    @Test
    fun `progress updates without a coroutine`() {
        val status = LibraryUpdateStatus()
        status.start()
        status.updateProgress(0.5f)
        status.progress.value shouldBe 0.5f
        status.updateProgress(1f)
        status.stop()
        status.progress.value shouldBe 1f
    }
}
