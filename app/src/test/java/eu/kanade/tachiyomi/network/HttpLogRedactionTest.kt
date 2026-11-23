package eu.kanade.tachiyomi.network

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import org.junit.jupiter.api.Test

class HttpLogRedactionTest {

    private fun logExchange(): String {
        val lines = mutableListOf<String>()
        val logging = HttpLoggingInterceptor { lines += it }.apply {
            level = HttpLoggingInterceptor.Level.HEADERS
            redactSensitiveHeaders()
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(logging)
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Set-Cookie", "session=secret-response-cookie")
                    .header("X-Visible", "visible-response")
                    .body("".toResponseBody())
                    .build()
            }
            .build()
        val request = Request.Builder()
            .url("https://example.test/")
            .header("Authorization", "Bearer secret-token")
            .header("Auth", "secret-auth")
            .header("Proxy-Authorization", "Basic secret-proxy")
            .header("Cookie", "session=secret-request-cookie")
            .header("X-Visible", "visible-request")
            .build()

        client.newCall(request).execute().close()
        return lines.joinToString("\n")
    }

    @Test
    fun `credentials and cookies never reach the log`() {
        logExchange().contains("secret") shouldBe false
    }

    @Test
    fun `ordinary headers stay visible for debugging`() {
        val log = logExchange()

        log shouldContain "visible-request"
        log shouldContain "visible-response"
    }
}
