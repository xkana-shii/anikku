@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.animesource.model

import kotlinx.serialization.json.JsonObject
import mihon.core.common.extensions.JsonObjectEmpty
import java.io.Serializable

interface SEpisode : Serializable {

    var url: String

    var name: String

    var date_upload: Long

    var episode_number: Float

    // AY -->
    var fillermark: Boolean
    // <-- AY

    var scanlator: String?

    // AY -->
    var summary: String?

    var preview_url: String?
    // <-- AY

    // ANK -->
    /** Extension lib 17: state the extension keeps with the episode; the app stores it and hands it back. */
    var memo: JsonObject
        get() = JsonObjectEmpty
        set(_) {}
    // ANK <--

    fun copyFrom(other: SEpisode) {
        memo = other.memo // ANK
        name = other.name
        url = other.url
        date_upload = other.date_upload
        episode_number = other.episode_number
        // AY -->
        fillermark = other.fillermark
        // <-- AY
        scanlator = other.scanlator
        // AY -->
        summary = other.summary
        preview_url = other.preview_url
        // <-- AY
    }

    companion object {
        fun create(): SEpisode {
            return SEpisodeImpl()
        }
    }

    var chapter_number: Float
        get() = episode_number
        set(value) {
            episode_number = value
        }
}
