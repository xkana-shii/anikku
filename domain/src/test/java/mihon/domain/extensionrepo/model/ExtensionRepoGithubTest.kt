package mihon.domain.extensionrepo.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// ANK -->
class ExtensionRepoGithubTest {

    private fun repo(url: String) = ExtensionRepo(url, "Repo", null, "", "key")

    @Test
    fun `repos hosted on GitHub name their owner`() {
        repo("https://raw.githubusercontent.com/yuzono/anime-repo/repo").githubOwner shouldBe "yuzono"
        repo("https://github.com/yuzono/anime-repo/raw/repo/index.pb").githubOwner shouldBe "yuzono"
        repo("https://kana-shii.github.io/repo").githubOwner shouldBe "kana-shii"
        repo("https://github.com/yuzono/anime-repo/raw/repo/index.pb").githubAvatarUrl shouldBe
            "https://github.com/yuzono.png?size=144"
    }

    @Test
    fun `repos elsewhere get no avatar and cause no request`() {
        repo("https://cdn.jsdelivr.net/gh/yuzono/anime-repo@repo").githubAvatarUrl shouldBe null
        repo("https://example.org/github.com/a/b/raw/").githubOwner shouldBe null
    }
}
// ANK <--
