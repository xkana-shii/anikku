package eu.kanade.tachiyomi.di

import android.app.Application
import dev.zacsweers.metro.createGraphFactory
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.mockk
import kotlinx.serialization.Serializable
import org.junit.jupiter.api.Test

class AppGraphTest {

    private val graph = createGraphFactory<AppGraph.Factory>().create(mockk<Application>(relaxed = true))

    @Serializable
    private data class Sample(val known: String, val optional: String? = null)

    @Test
    fun `serializers are singletons`() {
        graph.json shouldBeSameInstanceAs graph.json
        graph.xml shouldBeSameInstanceAs graph.xml
        graph.protoBuf shouldBeSameInstanceAs graph.protoBuf
    }

    @Test
    fun `json keeps the configuration extensions and backups rely on`() {
        graph.json.decodeFromString(Sample.serializer(), """{"known":"a","unknown":1}""") shouldBe Sample("a")
        graph.json.encodeToString(Sample.serializer(), Sample("a")) shouldBe """{"known":"a"}"""
    }
}
