package com.sharpbitstudio.okf.cli

import com.sharpbitstudio.okf.OkfException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class WriteAllTest {
    @TempDir
    lateinit var repo: File

    @Test
    fun `a failed write removes what it can when a created directory cannot be deleted again`() {
        val failure = assertThrows<OkfException> {
            writeAll(repo) { files ->
                files.directories("docs/sub")
                files.file("docs/sub/index.md", ByteArray(0))
                files.directories("other")
                repo.resolve("other/foreign.md").writeText("")
                throw IOException("disk full")
            }
        }
        assertEquals("cannot write other: disk full; the files created by this run were removed", failure.message)
        val left = repo.walkTopDown().filter { it != repo }.map { it.relativeTo(repo).invariantSeparatorsPath }.toSet()
        assertEquals(setOf("other", "other/foreign.md"), left)
    }
}
