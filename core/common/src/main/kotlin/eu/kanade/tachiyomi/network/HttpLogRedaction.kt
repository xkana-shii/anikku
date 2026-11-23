package eu.kanade.tachiyomi.network

import okhttp3.logging.HttpLoggingInterceptor

// ANK -->
private val SENSITIVE_HEADERS = listOf(
    "Authorization",
    "Auth",
    "Proxy-Authorization",
    "Cookie",
    "Set-Cookie",
)

/** Keeps credentials and session cookies out of HTTP logs. */
fun HttpLoggingInterceptor.redactSensitiveHeaders(): HttpLoggingInterceptor = apply {
    SENSITIVE_HEADERS.forEach(::redactHeader)
}
// ANK <--
