package tachiyomi.data

import io.kotest.matchers.collections.shouldBeEmpty
import org.junit.jupiter.api.Test
import java.io.File

// ANK -->
/**
 * The database driver is generated async, so `executeAsOne()`, `executeAsOneOrNull()` and `executeAsList()` throw
 * on a device. Unit tests run on the synchronous JDBC driver, where they work, so this looks for them in the
 * sources instead.
 */
class AsyncQueryUsageTest {

    @Test
    fun `no production code executes a query synchronously`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").isFile }
        val offenders = root.walkTopDown()
            .onEnter { it.name != "build" && it.name != ".git" && it.name != "test" }
            .filter { it.isFile && it.extension == "kt" && "${File.separator}main${File.separator}" in it.path }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    "${file.relativeTo(root)}:${index + 1}".takeIf { Regex("""\.executeAs(One|OneOrNull|List)\(""").containsMatchIn(line) }
                }
            }
            .toList()
        offenders.shouldBeEmpty()
    }
}
// ANK <--
