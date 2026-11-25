@file:OptIn(ExperimentalSerializationApi::class)

package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import tachiyomi.domain.category.model.Category

@Serializable
class BackupCategory(
    // ANK: a proto3 server omits zero values; always written for older readers
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) @ProtoNumber(1) var name: String = "",
    @ProtoNumber(2) var order: Long = 0,
    @ProtoNumber(3) var id: Long = 0,
    // @ProtoNumber(3) val updateInterval: Int = 0, 1.x value not used in 0.x
    // Bump by 100 to specify this is a 0.x value
    @ProtoNumber(100) var flags: Long = 0,
    // KMK -->
    @ProtoNumber(900) var hidden: Boolean = false,
    // KMK <--
    // ANK -->
    // SyncYomi's numbers (TachiyomiSY / Komi-kun #46). Older backups have none, so 0 means unknown.
    @ProtoNumber(601) var version: Long = 0,
    @ProtoNumber(602) var uid: Long = 0,
    @ProtoNumber(603) var lastModifiedAt: Long = 0,
    // ANK <--
) {
    fun toCategory(id: Long) = Category(
        id = id,
        name = this@BackupCategory.name,
        flags = this@BackupCategory.flags,
        order = this@BackupCategory.order,
        // KMK -->
        hidden = this@BackupCategory.hidden,
        // KMK <--
        // ANK -->
        uid = this@BackupCategory.uid,
        version = this@BackupCategory.version,
        lastModifiedAt = this@BackupCategory.lastModifiedAt,
        // ANK <--
    )
}

val backupCategoryMapper = { category: Category ->
    BackupCategory(
        id = category.id,
        name = category.name,
        order = category.order,
        flags = category.flags,
        // KMK -->
        hidden = category.hidden,
        // KMK <--
        // ANK -->
        uid = category.uid,
        version = category.version,
        lastModifiedAt = category.lastModifiedAt,
        // ANK <--
    )
}
