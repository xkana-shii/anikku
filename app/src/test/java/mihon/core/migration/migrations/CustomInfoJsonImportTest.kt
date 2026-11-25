package mihon.core.migration.migrations

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.manga.model.CustomMangaInfo
import java.io.File

// ANK -->
class CustomInfoJsonImportTest {

    @TempDir
    lateinit var directory: File

    private val rows = mutableMapOf<Long, CustomMangaInfo?>(1L to null, 2L to null)

    private fun import(file: File, corrupt: Boolean = false) = CustomInfoJsonImport(
        file = file,
        store = { infos -> infos.forEach { rows[it.id] = it.takeUnless(CustomMangaInfo::isEmpty) } },
        readBack = { id -> rows[id]?.let { if (corrupt) it.copy(title = "changed") else it } },
        exists = { id -> id in rows },
    )

    private fun edits(text: String) = File(directory, "edits.json").apply { writeText(text) }

    @Test
    fun `stores every edit, skips missing entries and keeps the file renamed`() = runBlocking<Unit> {
        val file = edits(
            """
            {"animes":[
              {"id":1,"title":"My title","genre":["A","B"],"status":2},
              {"id":2,"title":"  ","author":"Someone","status":0},
              {"id":99,"title":"Deleted entry"}
            ]}
            """.trimIndent(),
        )

        import(file).run() shouldBe CustomInfoJsonImport.Result.Imported(stored = 2, skipped = 1)

        rows[1] shouldBe CustomMangaInfo(id = 1, title = "My title", genre = listOf("A", "B"), status = 2)
        // Blank titles and status 0 meant "not edited" in the old file
        rows[2] shouldBe CustomMangaInfo(id = 2, title = null, author = "Someone")
        file.exists() shouldBe false
        File(directory, "edits.json.migrated").exists() shouldBe true
    }

    @Test
    fun `a mismatch keeps the file so the next start retries`() = runBlocking<Unit> {
        val file = edits("""{"animes":[{"id":1,"title":"My title"}]}""")

        import(file, corrupt = true).run().shouldBeInstanceOf<CustomInfoJsonImport.Result.Mismatch>()
        file.exists() shouldBe true

        // Running again stores the same values and finishes
        import(file).run() shouldBe CustomInfoJsonImport.Result.Imported(stored = 1, skipped = 0)
        rows[1] shouldBe CustomMangaInfo(id = 1, title = "My title")
    }

    @Test
    fun `an unreadable file is left alone`() = runBlocking<Unit> {
        val file = edits("{not json")

        import(file).run() shouldBe CustomInfoJsonImport.Result.Unreadable
        file.readText() shouldBe "{not json"
        rows.values.toList() shouldBe listOf(null, null)
    }

    @Test
    fun `no file means nothing to do`() = runBlocking<Unit> {
        import(File(directory, "edits.json")).run() shouldBe CustomInfoJsonImport.Result.NoFile
    }
}
// ANK <--
