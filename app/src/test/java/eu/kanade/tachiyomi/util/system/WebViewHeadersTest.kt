package eu.kanade.tachiyomi.util.system

import io.kotest.matchers.shouldBe
import okhttp3.Headers.Companion.headersOf
import org.junit.jupiter.api.Test

class WebViewHeadersTest {

    @Test
    fun `unsafe headers are removed`() {
        headersOf(
            "Origin", "https://example.test",
            "Host", "example.test",
            "Set-Cookie", "a=b",
            "Proxy-Authorization", "secret",
            "Connection", "upgrade",
            "Referer", "https://example.test/",
        ).toWebViewHeaders() shouldBe mapOf("Referer" to "https://example.test/")
    }

    @Test
    fun `the first value of a repeated header is kept`() {
        headersOf("X-Test", "first", "X-Test", "second").toWebViewHeaders() shouldBe mapOf("X-Test" to "first")
    }
}
