package exh.recs

import eu.kanade.tachiyomi.animesource.model.SAnime
import exh.recs.batch.Results
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

// ANK -->
/**
 * The merged recommendation screens keep their results in the back stack, so they survive process death
 * (TachiyomiSY 28e15bf07b made its routes serializable for the same reason). An entry's lib 17 memo is left
 * out of the saved state rather than breaking it.
 */
class RecommendsScreenSerializationTest {

    private fun <T> roundTrip(value: T): T {
        val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).use { out -> out.writeObject(value) } }.toByteArray()
        @Suppress("UNCHECKED_CAST")
        return ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as T }
    }

    private fun Any.args(): Any = javaClass.getDeclaredField("args").apply { isAccessible = true }.get(this)

    private val results = Results(
        recSourceName = "AniList",
        recSourceCategoryResId = 0,
        recAssociatedSourceId = null,
        results = mapOf(
            SAnime.create().apply {
                url = "/anime/1"
                title = "Ranked"
                memo = JsonObject(mapOf("token" to JsonPrimitive("t")))
            } to 3,
        ),
    )

    @Test
    fun `merged results survive the saved back stack`() {
        val browse = roundTrip(BrowseRecommendsScreen(BrowseRecommendsScreen.Args.MergedSourceMangas(results), false))
        val restored = (browse.args() as BrowseRecommendsScreen.Args.MergedSourceMangas).results
        restored.results.keys.single().title shouldBe "Ranked"
        restored.results.values.single() shouldBe 3

        val recommends = roundTrip(RecommendsScreen(RecommendsScreen.Args.MergedSourceMangas(listOf(results))))
        (recommends.args() as RecommendsScreen.Args.MergedSourceMangas).mergedResults.single().recSourceName shouldBe
            "AniList"
    }
}
// ANK <--
