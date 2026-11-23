package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import eu.kanade.tachiyomi.source.CatalogueSource
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

class SearchItemsTest {

    // A plain proxy: MockK serializes calls on a reflection lock, which stalls the concurrency test
    private fun source(id: Long, name: String = "Source", lang: String = "en"): CatalogueSource {
        return Proxy.newProxyInstance(
            CatalogueSource::class.java.classLoader,
            arrayOf(CatalogueSource::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "getId" -> id
                "getName" -> name
                "getLang" -> lang
                "hashCode" -> id.hashCode()
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> "Source($id)"
                else -> throw UnsupportedOperationException(method.name)
            }
        } as CatalogueSource
    }

    private val byName = { _: Map<CatalogueSource, SearchItemResult> ->
        compareBy<CatalogueSource> { "${it.name.lowercase()} (${it.lang})" }
    }

    @Test
    fun `sources sharing a name and language are all kept`() {
        val first = source(1)
        val second = source(2)
        val items = mapOf<CatalogueSource, SearchItemResult>(
            second to SearchItemResult.Loading,
            first to SearchItemResult.Loading,
        )

        sortSearchItems(items, byName(items)).keys.map { it.id } shouldContainExactly listOf(1L, 2L)
    }

    @Test
    fun `primary comparator order wins over the id tie-breaker`() {
        val later = source(1, name = "Zebra")
        val earlier = source(2, name = "Alpha")
        val items = mapOf<CatalogueSource, SearchItemResult>(
            later to SearchItemResult.Loading,
            earlier to SearchItemResult.Loading,
        )

        sortSearchItems(items, byName(items)).keys.map { it.id } shouldContainExactly listOf(2L, 1L)
    }

    @Test
    fun `result for a source outside the current search is ignored`() {
        val current = source(1)
        val stale = source(2)
        val items: PersistentMap<CatalogueSource, SearchItemResult> =
            persistentMapOf(current to SearchItemResult.Loading)

        val updated = items.withSearchResult(stale, SearchItemResult.Success(emptyList()), byName)

        updated.keys.map { it.id } shouldContainExactly listOf(1L)
    }

    @Test
    fun `concurrent results never leave a source loading`() = runBlocking<Unit> {
        val sources = (1L..64L).map { source(it) }
        val initial = sortSearchItems(
            sources.associateWith { SearchItemResult.Loading },
            compareBy { it.id },
        )
        val state = MutableStateFlow(initial)

        sources.map { source ->
            async(Dispatchers.Default) {
                state.update {
                    it.withSearchResult(source, SearchItemResult.Success(emptyList()), byName)
                }
            }
        }.awaitAll()

        state.value.size shouldBe sources.size
        state.value.values.count { it is SearchItemResult.Loading } shouldBe 0
    }
}
