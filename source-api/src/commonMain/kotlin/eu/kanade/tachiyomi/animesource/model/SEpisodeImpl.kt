@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.animesource.model

import kotlinx.serialization.json.JsonObject
import mihon.core.common.extensions.JsonObjectEmpty

class SEpisodeImpl : SEpisode {

    override lateinit var url: String

    override lateinit var name: String

    override var date_upload: Long = 0

    override var episode_number: Float = -1f

    // AY -->
    override var fillermark: Boolean = false
    // <-- AY

    override var scanlator: String? = null

    // AY -->
    override var summary: String? = null

    override var preview_url: String? = null
    // <-- AY

    @Transient
    override var memo: JsonObject = JsonObjectEmpty // ANK: not java-serializable, kept out of saved state
}
