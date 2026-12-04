package eu.kanade.tachiyomi.util.lang

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.File

// ANK -->
class HashIntegrityTest {

    @Test
    fun `github digests and bare hex are read, anything else is not`() {
        val hex = "a".repeat(64)
        Hash.extractSha256("sha256:$hex") shouldBe hex
        Hash.extractSha256(" SHA256:${hex.uppercase()} ") shouldBe hex
        Hash.extractSha256(hex) shouldBe hex
        Hash.extractSha256("sha512:$hex") shouldBe null
        Hash.extractSha256("sha256:abc") shouldBe null
        Hash.extractSha256(null) shouldBe null
    }

    @Test
    fun `a file hashes like its bytes`() {
        val file = File.createTempFile("hash", ".bin").apply { deleteOnExit() }
        val bytes = ByteArray(100_000) { it.toByte() }
        file.writeBytes(bytes)
        Hash.sha256(file) shouldBe Hash.sha256(bytes)
    }
}
// ANK <--
