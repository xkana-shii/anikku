package eu.kanade.tachiyomi.ui.player

import eu.kanade.tachiyomi.ui.player.controls.swipeSpeed
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// ANK -->
class PlayerGestureMathTest {

    @Test
    fun `swiping while holding changes the speed in small steps and stays in range`() {
        swipeSpeed(2.0, 100f) shouldBe 2.2
        swipeSpeed(2.0, -100f) shouldBe 1.8
        swipeSpeed(3.9, 1000f) shouldBe 4.0
        swipeSpeed(0.3, -1000f) shouldBe 0.25
    }

    @Test
    fun `a pinch zooms and a pan moves by the scaled picture size`() {
        val zoomed = VideoTransform().transformed(2f, 0f, 0f, 1000, 500)
        zoomed shouldBe VideoTransform(zoom = 2f)

        val moved = zoomed.transformed(1f, 200f, -100f, 1000, 500)
        moved shouldBe VideoTransform(zoom = 2f, panX = 0.1f, panY = -0.1f)
    }

    @Test
    fun `zoom and pan stop at their limits`() {
        VideoTransform().transformed(100f, 1e6f, -1e6f, 1000, 500) shouldBe
            VideoTransform(VideoTransform.MAX_ZOOM, VideoTransform.MAX_PAN, -VideoTransform.MAX_PAN)
        VideoTransform().transformed(0.01f, 0f, 0f, 1000, 500).zoom shouldBe VideoTransform.MIN_ZOOM
    }
}
// ANK <--
