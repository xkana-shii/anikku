package eu.kanade.tachiyomi.ui.player

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.File

// ANK -->
class PlayerLifecycleTest {

    @Test
    fun `the player outlives its screen only for a configuration change or background playback`() {
        PlayerLifecycle.keepsPlayingAfterDestroy(false, changingConfigurations = true, playingInBackground = false) shouldBe
            true
        PlayerLifecycle.keepsPlayingAfterDestroy(false, changingConfigurations = false, playingInBackground = true) shouldBe
            true
        // Back from the player, or the system finishing it with nothing playing on
        PlayerLifecycle.keepsPlayingAfterDestroy(false, changingConfigurations = false, playingInBackground = false) shouldBe
            false
        // Replaced by a screen for another anime, which must not inherit this player
        PlayerLifecycle.keepsPlayingAfterDestroy(true, changingConfigurations = true, playingInBackground = true) shouldBe
            false
    }

    @Test
    fun `only a system stop of the current service closes the player`() {
        PlayerLifecycle.serviceStopClosesPlayer(playing = true, createdGeneration = 3, currentGeneration = 3) shouldBe true
        // stop() or close() asked for it: they bump the generation and close the player themselves
        PlayerLifecycle.serviceStopClosesPlayer(playing = true, createdGeneration = 3, currentGeneration = 4) shouldBe false
        // An old instance ending after stop() and a new start() must not close the new playback
        PlayerLifecycle.serviceStopClosesPlayer(playing = true, createdGeneration = 2, currentGeneration = 3) shouldBe false
        PlayerLifecycle.serviceStopClosesPlayer(playing = false, createdGeneration = 3, currentGeneration = 3) shouldBe false
    }

    @Test
    fun `hardware decoding is set aside without a surface and comes back unchanged`() {
        PlayerLifecycle.hwdecToPark("mediacodec,mediacodec-copy") shouldBe "mediacodec,mediacodec-copy"
        PlayerLifecycle.hwdecToPark("no") shouldBe null
        PlayerLifecycle.hwdecToPark(null) shouldBe null

        // mpv gives user-data back as a JSON string; restoring it quoted grew the quotes on every reopen
        PlayerLifecycle.hwdecToRestore("\"mediacodec-copy\"") shouldBe "mediacodec-copy"
        PlayerLifecycle.hwdecToRestore("mediacodec") shouldBe "mediacodec"
        PlayerLifecycle.hwdecToRestore("\"\"") shouldBe null
        PlayerLifecycle.hwdecToRestore(null) shouldBe null
    }

    /**
     * Kotlin runs property initializers and init blocks in order, so a property declared below the holder's init block
     * is still null while it runs: the audio focus listener was, and crashed the player as it opened.
     */
    @Test
    fun `no property of the player holder is declared after its init block`() {
        val source = File("src/main/java/eu/kanade/tachiyomi/ui/player/PlayerMediaHolder.kt").readText()
        val afterInit = source.substringAfter("\n    init {").substringBefore("\n    companion object")
        Regex("""^ {4}(?:(?:private|internal|protected|override|public|lateinit) )*(?:val|var) """, RegexOption.MULTILINE)
            .findAll(afterInit)
            .map { it.value }
            .toList()
            .shouldBeEmpty()
    }
}
// ANK <--
