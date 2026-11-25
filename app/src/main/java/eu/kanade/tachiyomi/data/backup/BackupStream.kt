// ANK -->
package eu.kanade.tachiyomi.data.backup

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.LegacyBackup
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.IOException

/**
 * Reads and writes backups one entry at a time, so neither creating nor restoring a backup holds the whole
 * library, or its encoded bytes, in memory.
 *
 * A backup is a protobuf message whose entries are one repeated field (501, or 3 in old Aniyomi backups).
 * Protobuf merges repeated fields written one after another, so a file written entry by entry is the same
 * message as one encoded at once, and older versions read it unchanged.
 */
object BackupStream {

    /** Where entries live: 501 in current backups, 3 in old Aniyomi ones. */
    const val ENTRY_FIELD = 501
    const val LEGACY_ENTRY_FIELD = 3
    private const val LEGACY_FLAG_FIELD = 500

    private const val WIRE_VARINT = 0
    private const val WIRE_FIXED64 = 1
    private const val WIRE_LENGTH_DELIMITED = 2
    private const val WIRE_FIXED32 = 5

    /** What a first pass needs from an entry; the rest is skipped by the decoder. */
    @Serializable
    class EntryHeader(
        @ProtoNumber(1) val source: Long = 0,
        @ProtoNumber(2) val url: String = "",
        @ProtoNumber(3) val title: String = "",
        @ProtoNumber(18) val tracking: List<TrackerHeader> = emptyList(),
        @ProtoNumber(106) val lastModifiedAt: Long = 0,
        @ProtoNumber(502) val parentId: Long? = null,
        @ProtoNumber(503) val id: Long? = null,
    )

    @Serializable
    class TrackerHeader(@ProtoNumber(1) val syncId: Int = 0)

    class Index(
        val legacy: Boolean,
        /** In file order. */
        val entries: List<EntryHeader>,
        /** Everything but the entries. */
        val rest: Backup,
    )

    /** Reads everything but the entries in full, and only the header of each entry. */
    fun index(source: BufferedSource, protoBuf: ProtoBuf): Index {
        val rest = Buffer()
        val headers = mutableListOf<EntryHeader>()
        var legacyFlag: Boolean? = null
        forEachField(source) { field, wireType, payload ->
            when {
                (field == ENTRY_FIELD || field == LEGACY_ENTRY_FIELD) && wireType == WIRE_LENGTH_DELIMITED -> {
                    headers += protoBuf.decodeFromByteArray(EntryHeader.serializer(), payload)
                }
                else -> {
                    if (field == LEGACY_FLAG_FIELD && wireType == WIRE_VARINT) legacyFlag = payload.single() != 0.toByte()
                    writeField(rest, field, wireType, payload)
                }
            }
        }
        // As BackupDetector: only current backups write the flag at 500
        val legacy = legacyFlag ?: true
        val restBytes = rest.readByteArray()
        val restBackup = if (legacy) {
            protoBuf.decodeFromByteArray(LegacyBackup.serializer(), restBytes).toBackup()
        } else {
            protoBuf.decodeFromByteArray(Backup.serializer(), restBytes)
        }
        return Index(legacy, headers, restBackup.copy(backupManga = emptyList()))
    }

    /** Calls [block] for every entry in file order, decoding one at a time. */
    fun forEachEntry(source: BufferedSource, protoBuf: ProtoBuf, block: (index: Int, entry: BackupManga) -> Unit) {
        var index = 0
        forEachField(source) { field, wireType, payload ->
            if ((field == ENTRY_FIELD || field == LEGACY_ENTRY_FIELD) && wireType == WIRE_LENGTH_DELIMITED) {
                block(index++, protoBuf.decodeFromByteArray(BackupManga.serializer(), payload))
            }
        }
    }

    /** Writes one entry as its own field, to be followed by more entries and [writeRest]. */
    fun writeEntry(sink: BufferedSink, protoBuf: ProtoBuf, entry: BackupManga) {
        val payload = protoBuf.encodeToByteArray(BackupManga.serializer(), entry)
        writeField(sink, ENTRY_FIELD, WIRE_LENGTH_DELIMITED, payload)
    }

    /** Writes everything but the entries. */
    fun writeRest(sink: BufferedSink, protoBuf: ProtoBuf, backup: Backup) {
        sink.write(protoBuf.encodeToByteArray(Backup.serializer(), backup.copy(backupManga = emptyList())))
    }

    private inline fun forEachField(source: BufferedSource, block: (field: Int, wireType: Int, payload: ByteArray) -> Unit) {
        while (!source.exhausted()) {
            val tag = source.readVarint()
            val field = (tag ushr 3).toInt()
            val wireType = (tag and 0x7).toInt()
            val payload = when (wireType) {
                WIRE_VARINT -> Buffer().also { it.writeVarint(source.readVarint()) }.readByteArray()
                WIRE_FIXED64 -> source.readByteArray(8)
                WIRE_LENGTH_DELIMITED -> source.readByteArray(source.readVarint())
                WIRE_FIXED32 -> source.readByteArray(4)
                else -> throw IOException("Unsupported protobuf wire type $wireType in field $field")
            }
            block(field, wireType, payload)
        }
    }

    private fun writeField(sink: BufferedSink, field: Int, wireType: Int, payload: ByteArray) {
        sink.writeVarint((field.toLong() shl 3) or wireType.toLong())
        if (wireType == WIRE_LENGTH_DELIMITED) sink.writeVarint(payload.size.toLong())
        sink.write(payload)
    }

    private fun BufferedSource.readVarint(): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            val byte = readByte().toInt()
            result = result or ((byte and 0x7F).toLong() shl shift)
            if (byte and 0x80 == 0) return result
            shift += 7
        }
        throw IOException("Malformed varint")
    }

    private fun BufferedSink.writeVarint(value: Long) {
        var v = value
        while (v and 0x7F.inv().toLong() != 0L) {
            writeByte(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        writeByte(v.toInt())
    }
}
// ANK <--
