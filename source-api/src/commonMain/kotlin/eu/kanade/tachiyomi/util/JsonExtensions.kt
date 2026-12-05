package eu.kanade.tachiyomi.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.okio.decodeFromBufferedSource
import kotlinx.serialization.serializer
import okhttp3.Response
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// ANK --> extensions-lib 17 helpers, using the app's Json like the lib
inline fun <reified T> String.parseAs(transform: (String) -> String): T =
    Injekt.get<Json>().decodeFromString(serializer<T>(), transform(this))

inline fun <reified T> String.parseAs(): T = Injekt.get<Json>().decodeFromString(serializer<T>(), this)

inline fun <reified T> Response.parseAs(transform: (String) -> String): T = body.string().parseAs(transform)

inline fun <reified T> Response.parseAs(): T = use {
    Injekt.get<Json>().decodeFromBufferedSource(serializer<T>(), body.source())
}
// ANK <--
