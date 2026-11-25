package tachiyomi.domain.category.model

import java.io.Serializable

data class Category(
    val id: Long,
    val name: String,
    val order: Long,
    val flags: Long,
    // KMK -->
    val hidden: Boolean,
    // KMK <--
    // ANK -->
    /** Device-independent identity used by sync; 0 for the system category. */
    val uid: Long = 0,
    val version: Long = 0,
    /** Epoch seconds. */
    val lastModifiedAt: Long = 0,
    // ANK <--
) : Serializable {

    val isSystemCategory: Boolean = id == UNCATEGORIZED_ID

    companion object {
        const val UNCATEGORIZED_ID = 0L
    }
}
