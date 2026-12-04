package mihon.domain.extension.model

// ANK -->
// How much adult content an extension's sources hold (Mihon 0fbaa1ece). Extensions publish it
// as aniyomix.contentWarning (0, 1, 2); older ones only have the tachiyomi.animeextension.nsfw flag.
enum class ContentWarning {
    SAFE,
    MIXED,
    NSFW,
    ;

    companion object {
        fun fromMetadata(contentWarning: Int?, nsfw: Int): ContentWarning = when (contentWarning) {
            null -> if (nsfw == 1) NSFW else SAFE
            1 -> MIXED
            2 -> NSFW
            else -> SAFE
        }
    }
}
// ANK <--
