package mihon.core.common.extensions

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

// ANK -->
// Extension lib 17: extensions read JsonObject.EMPTY through these, so the class and package must stay
val JsonObjectEmpty = JsonObject(emptyMap())

val JsonObjectEmptyBytes = byteArrayOf(0x7B, 0x7D)

val JsonObject.Companion.EMPTY: JsonObject
    inline get() = JsonObjectEmpty

fun JsonObject.toByteArray(): ByteArray = toString().encodeToByteArray()

fun ByteArray.toJsonObject(): JsonObject = Json.decodeFromString<JsonObject>(decodeToString())

/** The memo stored as text, or an empty object when it is blank or not a JSON object. */
fun String.toJsonObjectOrEmpty(): JsonObject =
    runCatching { Json.decodeFromString<JsonObject>(this) }.getOrDefault(JsonObjectEmpty)
// ANK <--
