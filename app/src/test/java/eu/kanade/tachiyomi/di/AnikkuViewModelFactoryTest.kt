package eu.kanade.tachiyomi.di

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.MutableCreationExtras
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

class AnikkuViewModelFactoryTest {

    private class Known : ViewModel()

    private class Unknown : ViewModel()

    private val factory = AnikkuViewModelFactory(mapOf(Known::class to { Known() }))

    @Test
    fun `creates a contributed ViewModel`() {
        factory.create(Known::class, MutableCreationExtras()).shouldBeInstanceOf<Known>()
    }

    @Test
    fun `every request creates a new instance so the screen's store decides reuse`() {
        factory.create(Known::class, MutableCreationExtras()) shouldNotBe factory.create(Known::class, MutableCreationExtras())
    }

    @Test
    fun `a ViewModel missing from the graph fails with its name`() {
        shouldThrow<IllegalStateException> {
            factory.create(Unknown::class, MutableCreationExtras())
        }.message shouldContain "Unknown"
    }
}
