@file:OptIn(ExperimentalSerializationApi::class)

package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class BackupPreference(
    @ProtoNumber(1) val key: String,
    @ProtoNumber(2) val value: PreferenceValue,
)

@Serializable
data class BackupSourcePreferences(
    // ANK: a proto3 server omits zero values; always written for older readers
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) @ProtoNumber(1) val sourceKey: String = "",
    // ANK: a proto3 server omits zero values; always written for older readers
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) @ProtoNumber(2) val prefs: List<BackupPreference> = emptyList(),
)

@Serializable
sealed class PreferenceValue

@Serializable
data class IntPreferenceValue(val value: Int) : PreferenceValue()

@Serializable
data class LongPreferenceValue(val value: Long) : PreferenceValue()

@Serializable
data class FloatPreferenceValue(val value: Float) : PreferenceValue()

@Serializable
data class StringPreferenceValue(val value: String) : PreferenceValue()

@Serializable
data class BooleanPreferenceValue(val value: Boolean) : PreferenceValue()

@Serializable
data class StringSetPreferenceValue(val value: Set<String>) : PreferenceValue()
