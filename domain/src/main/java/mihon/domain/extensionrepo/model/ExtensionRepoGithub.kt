package mihon.domain.extensionrepo.model

// ANK -->
// A repo hosted on GitHub shows its owner's avatar when the app has no icon of its own for it
// (Komikku 94fc13cd24)

/**
 * GitHub owner of the repository hosting this repo, or null when [ExtensionRepo.baseUrl] isn't on GitHub.
 *
 * Recognized URLs:
 * - `https://raw.githubusercontent.com/<owner>/<repo>/...`
 * - `https://github.com/<owner>/<repo>/raw/...` (or `/blob/`)
 * - `https://<owner>.github.io/...`
 */
val ExtensionRepo.githubOwner: String?
    get() = GITHUB_URL_REGEXES.firstNotNullOfOrNull { it.find(baseUrl)?.groupValues?.get(1) }

/** Avatar of the [githubOwner], used as the repo icon. Only GitHub-hosted repos get one. */
val ExtensionRepo.githubAvatarUrl: String?
    get() = githubOwner?.let { "https://github.com/$it.png?size=$GITHUB_AVATAR_SIZE" }

private const val GITHUB_AVATAR_SIZE = 144

// GitHub user and organization names only contain letters, digits and hyphens
private const val GITHUB_OWNER = "([A-Za-z0-9](?:[A-Za-z0-9-]{0,38}))"

private val GITHUB_URL_REGEXES = listOf(
    Regex("""^https://raw\.githubusercontent\.com/$GITHUB_OWNER/[^/]+/""", RegexOption.IGNORE_CASE),
    Regex("""^https://github\.com/$GITHUB_OWNER/[^/]+/(?:raw|blob)/""", RegexOption.IGNORE_CASE),
    Regex("""^https://$GITHUB_OWNER\.github\.io(?:/|$)""", RegexOption.IGNORE_CASE),
)
// ANK <--
