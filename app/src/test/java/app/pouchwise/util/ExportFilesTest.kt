package app.pouchwise.util

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ExportFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()
    private val now = 1_765_180_800_000L
    private val min = 60_000L

    private fun file(name: String, writtenAt: Long): File =
        File(tmp.root, name).apply { writeText("x"); setLastModified(writtenAt) }

    private fun left(): List<String> = tmp.root.list().orEmpty().sorted()

    @Test
    fun aNewExportClearsEveryEarlierCopy() {
        file("pouchwise-20251208-0758.csv", now - 2 * min)
        file("pouchwise-20251208-0805.json", now + 5 * min)   // written before the clock was set back
        Export.clearExports(tmp.root)
        assertEquals(emptyList<String>(), left())
    }

    @Test
    fun atStartCopiesOlderThanAnHourGo() {
        file("old.csv", now - 61 * min)
        file("recent.json", now - 59 * min)
        Export.clearOldExports(tmp.root, now)
        assertEquals(listOf("recent.json"), left())
    }

    @Test
    fun noExportFolderYetIsFine() {
        val none = File(tmp.root, "exports")
        Export.clearOldExports(none, now)
        Export.clearExports(none)
        assertEquals(emptyList<String>(), left())
    }
}
