@file:OptIn(ExperimentalSerializationApi::class)

package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import mihon.domain.extensionrepo.model.ExtensionRepo

@Serializable
class BackupExtensionRepos(
    // ANK: a proto3 server omits zero values; always written for older readers
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) @ProtoNumber(1) var baseUrl: String = "",
    // ANK: a proto3 server omits zero values; always written for older readers
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) @ProtoNumber(2) var name: String = "",
    // ANK: a proto3 server omits unset values; null was never written
    @ProtoNumber(3) var shortName: String? = null,
    // ANK: a proto3 server omits zero values; always written for older readers
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) @ProtoNumber(4) var website: String = "",
    // ANK: a proto3 server omits zero values; always written for older readers
    @EncodeDefault(EncodeDefault.Mode.ALWAYS) @ProtoNumber(5) var signingKeyFingerprint: String = "",
)

val backupExtensionReposMapper = { repo: ExtensionRepo ->
    BackupExtensionRepos(
        baseUrl = repo.baseUrl,
        name = repo.name,
        shortName = repo.shortName,
        website = repo.website,
        signingKeyFingerprint = repo.signingKeyFingerprint,
    )
}
