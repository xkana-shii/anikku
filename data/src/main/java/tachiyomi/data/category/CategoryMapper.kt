package tachiyomi.data.category

import tachiyomi.domain.category.model.Category

object CategoryMapper {
    fun mapCategory(
        id: Long,
        name: String,
        order: Long,
        flags: Long,
        // KMK -->
        hidden: Long,
        // KMK <--
        // ANK -->
        uid: Long,
        version: Long,
        lastModifiedAt: Long,
        // ANK <--
    ): Category {
        return Category(
            id = id,
            name = name,
            order = order,
            flags = flags,
            // KMK -->
            hidden = hidden == 1L,
            // KMK <--
            // ANK -->
            uid = uid,
            version = version,
            lastModifiedAt = lastModifiedAt,
            // ANK <--
        )
    }
}
