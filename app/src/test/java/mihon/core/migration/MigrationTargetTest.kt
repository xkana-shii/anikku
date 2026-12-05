package mihon.core.migration

import eu.kanade.tachiyomi.BuildConfig
import io.kotest.matchers.shouldBe
import mihon.core.migration.migrations.migrations
import org.junit.jupiter.api.Test

// ANK -->
class MigrationTargetTest {

    private fun migration(version: Float) = object : Migration {
        override val version = version
        override suspend fun invoke(migrationContext: MigrationContext) = true
    }

    @Test
    fun `a migration numbered past the version code is still reached`() {
        nextMigrationTarget(17, listOf(migration(8f), migration(19f), migration(Migration.ALWAYS))) shouldBe 19
        nextMigrationTarget(20, listOf(migration(8f), migration(19f))) shouldBe 20
        nextMigrationTarget(17, listOf(migration(Migration.ALWAYS))) shouldBe 17
    }

    @Test
    fun `no migration is numbered so far ahead that later ones would be skipped`() {
        // A stray number like Komikku's 77 would mark every migration below it as applied
        (migrations.filterNot { it.isAlways }.maxOf { it.version } <= BuildConfig.VERSION_CODE + 5) shouldBe true
    }
}
// ANK <--
