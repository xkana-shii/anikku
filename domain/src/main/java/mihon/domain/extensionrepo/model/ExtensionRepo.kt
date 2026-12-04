package mihon.domain.extensionrepo.model

data class ExtensionRepo(
    val baseUrl: String,
    val name: String,
    val shortName: String?,
    val website: String,
    val signingKeyFingerprint: String,
    // ANK --> Extension stores (Mihon #3349, Aniyomi #2375)
    // False for a store in the new index format, whose index url is [baseUrl]
    val isLegacy: Boolean = true,
    // Where a new-format store lists its extensions when not in the index itself
    val extensionListUrl: String? = null,
    val discord: String? = null,
    // ANK <--
)
