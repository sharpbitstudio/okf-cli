package com.sharpbitstudio.okf.cli

import com.sharpbitstudio.okf.cli.CliRepo.Companion.WINDOWS
import com.sharpbitstudio.okf.cli.CliRepo.Companion.guide
import com.sharpbitstudio.okf.cli.CliRepo.Companion.rootIndex
import com.sharpbitstudio.okf.cli.CliRepo.Run
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class OkfUndocumentedCliTest {
    @TempDir
    lateinit var home: File

    @TempDir
    lateinit var dir: File

    private lateinit var repo: CliRepo

    @BeforeEach
    fun setUp() {
        repo = CliRepo(home, dir)
        repo.write("okf.yaml", "$CONFIG$KEYS")
        repo.write("docs/index.md", rootIndex())
        repo.write("docs/app.md", guide("src/main/app/**"))
        repo.write("src/main/app/App.kt", "class App\n")
        repo.write("src/main/old/Old.kt", "class Old\n")
        repo.commit("base")
    }

    @Test
    fun `the files without a document, sorted by code unit, one per line that ends with LF`() {
        listOf("src/main/old/a.kt", "src/main/old/B.kt", "src/main/old-er/C.kt", "src/main/Main.kt", "src/main/old/package-info.java", "src/test/T.kt")
            .forEach { repo.write(it, "x\n") }
        repo.commit("more")
        val expected = Run(
            0,
            "src/main/Main.kt\nsrc/main/old-er/C.kt\nsrc/main/old/B.kt\nsrc/main/old/Old.kt\nsrc/main/old/a.kt\n",
            "okf undocumented: 5 of 6 files under docs_required_for have no document.\n",
        )
        assertEquals(expected, repo.run("undocumented"))
        assertEquals(expected, repo.run("undocumented", githubActions = true))
        assertCheckCounts(5, 6)
    }

    @Test
    fun `nothing on stdout when every file has a document, or the exceptions take every file`() {
        repo.write("docs/old.md", guide("src/main/old/**"))
        assertEquals(Run(0, "", "okf undocumented: 0 of 2 files under docs_required_for have no document.\n"), repo.run("undocumented"))

        repo.write("okf.yaml", "${CONFIG}docs_required_for: [\"src/main/**\"]\ndocs_required_except: [\"src/**\"]\n")
        assertEquals(Run(0, "", "okf undocumented: 0 of 0 files under docs_required_for have no document.\n"), repo.run("undocumented"))
    }

    @Test
    fun `a glob that matches no file fails after the list, with the lines of check`() {
        repo.write("okf.yaml", "${CONFIG}docs_required_for: [\"lib/**\", \"src/main/**\", \"gen/**\"]\n")
        val problems = "  - okf.yaml: docs_required_for 'lib/**' matches no file in the repo\n" +
            "  - okf.yaml: docs_required_for 'gen/**' matches no file in the repo\n"
        assertEquals(Run(1, "src/main/old/Old.kt\n", "okf undocumented found 2 problem(s):\n$problems"), repo.run("undocumented"))
        assertEquals("okf check found 2 problem(s):\n$problems", repo.run("check").err)

        repo.write("okf.yaml", "${CONFIG}docs_required_for: [\"lib/**\"]\n")
        assertEquals(
            Run(1, "", "okf undocumented found 1 problem(s):\n  - okf.yaml: docs_required_for 'lib/**' matches no file in the repo\n"),
            repo.run("undocumented"),
        )
    }

    @Test
    fun `without docs_required_for, or with an empty list, it stops with exit 2`() {
        listOf("", "docs_required_for: []\n").forEach {
            repo.write("okf.yaml", "$CONFIG$it")
            assertEquals(Run(2, "", "okf undocumented: okf.yaml has no docs_required_for\n"), repo.run("undocumented"), it)
        }
    }

    @Test
    fun `untracked files are listed, deleted and ignored ones and submodules are not`() {
        repo.write("src/main/gone/Gone.kt", "class Gone\n")
        repo.submodule("src/main/sub")
        repo.write(".gitignore", "/src/main/gen/\n")
        repo.commit("more")
        assertTrue(dir.resolve("src/main/gone/Gone.kt").delete())
        repo.write("src/main/gen/Gen.kt", "class Gen\n")
        repo.write("src/main/new/New.kt", "class New\n")
        assertEquals(
            Run(
                0,
                "src/main/new/New.kt\nsrc/main/old/Old.kt\n",
                "okf undocumented: 2 of 3 files under docs_required_for have no document.\n",
            ),
            repo.run("undocumented"),
        )
        assertCheckCounts(2, 3)
    }

    @Test
    fun `a document that does not count and one with invalid frontmatter cover nothing`() {
        repo.write("docs/draft.md", guide("src/main/old/**", extra = "status: draft\n"))
        repo.write("docs/broken.md", "---\ntype: [\n---\n# Broken\n\ntext\n")
        assertEquals(
            Run(0, "src/main/old/Old.kt\n", "okf undocumented: 1 of 2 files under docs_required_for have no document.\n"),
            repo.run("undocumented"),
        )
    }

    @Test
    fun `a document that cannot be read stops the command`() {
        val run = repo.withUnreadable("docs/app.md") { repo.run("undocumented") }
        assertEquals(1, run.code, run.toString())
        assertEquals("", run.out)
        assertTrue(run.err.matches(Regex("okf undocumented: cannot read docs/app\\.md: .+\n")), run.err)
    }

    @Test
    fun `the bundle is read by the OKF version it declares`() {
        repo.write("docs/.notes/old.md", guide("src/main/old/**"))
        assertEquals(
            Run(0, "src/main/old/Old.kt\n", "okf undocumented: 1 of 2 files under docs_required_for have no document.\n"),
            repo.run("undocumented"),
        )
        repo.write("docs/index.md", rootIndex("0.2"))
        assertEquals(Run(0, "", "okf undocumented: 0 of 2 files under docs_required_for have no document.\n"), repo.run("undocumented"))
    }

    @Test
    fun `control characters and line separators in a path are escaped`() {
        repo.write("okf.yaml", "${CONFIG}docs_required_for: [\"src/main/**/*.kt\"]\n") // A final `**` does not match a path with a line break.
        val (name, shown) = if (WINDOWS) "a\u2028b\u0085c.kt" to "a\\u2028b\\u0085c.kt" else "a\tb\nc.kt" to "a\\u0009b\\u000ac.kt"
        repo.write("src/main/odd/$name", "class A\n")
        assertEquals(
            Run(
                0,
                "src/main/odd/$shown\nsrc/main/old/Old.kt\n",
                "okf undocumented: 2 of 3 files under docs_required_for have no document.\n",
            ),
            repo.run("undocumented"),
        )
    }

    private fun assertCheckCounts(undocumented: Int, required: Int) {
        val out = repo.run("check").out
        assertTrue(out.startsWith("OKF INFO: $undocumented of $required files under docs_required_for have no document; "), out)
    }

    private companion object {
        const val CONFIG = "schema_version: 1\nrepo: test-repo\n"
        const val KEYS = "docs_required_for: [\"src/main/**\"]\ndocs_required_except: [\"**/package-info.java\"]\n"
    }
}
