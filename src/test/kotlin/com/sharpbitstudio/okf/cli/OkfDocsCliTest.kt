package com.sharpbitstudio.okf.cli

import com.sharpbitstudio.okf.cli.CliRepo.Companion.WINDOWS
import com.sharpbitstudio.okf.cli.CliRepo.Companion.guide
import com.sharpbitstudio.okf.cli.CliRepo.Companion.junction
import com.sharpbitstudio.okf.cli.CliRepo.Companion.rootIndex
import com.sharpbitstudio.okf.cli.CliRepo.Run
import com.sharpbitstudio.okf.symbolicLink
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.io.File

class OkfDocsCliTest {
    @TempDir
    lateinit var home: File

    @TempDir
    lateinit var dir: File

    private lateinit var repo: CliRepo

    @BeforeEach
    fun setUp() {
        repo = CliRepo(home, dir)
        repo.write("okf.yaml", "${CONFIG}docs_required_for: [\"src/**\"]\ndocs_required_except: [\"src/gen/**\"]\n")
        repo.write("docs/index.md", rootIndex())
        repo.write("docs/guides/PAY.md", guide("src/pay/Card*.kt"))
        repo.write("docs/adr/ADR-007-pay.md", adr("**/pay/Ca*"))
        repo.write("src/pay/Card.kt", "class Card\n")
        repo.write("src/pay/Cash.kt", "class Cash\n")
        repo.write("src/pay/New.kt", "class New\n")
        repo.write("src/gen/pay/Case.kt", "class Case\n")
        repo.write("src/gen/pay/Card.kt", "class Card\n")
        repo.write("tools/run.sh", "true\n")
        repo.commit("base")
    }

    @Test
    fun `the documents of a file, the ones that count first, and the closing line`() {
        repo.write("docs/zz.md", guide("src/pay/Card.kt"))
        repo.write("docs/a.md", guide("src/pay/Card.kt", extra = "status: draft\n"))
        repo.write("docs/old.md", guide("src/pay/Card.kt", extra = "status: deprecated\n"))
        repo.write("docs/broken.md", "---\ntype: [\n---\n# Broken\n\ntext\n")
        assertDocs(
            "src/pay/Card.kt\n" +
                "  docs/guides/PAY.md\n" +
                "  docs/zz.md\n" +
                "  docs/a.md (does not count for docs_required_for: status is draft)\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "  docs/old.md (does not count for docs_required_for: status is deprecated)\n" +
                "src/pay/Cash.kt\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "  no document counts; docs_required_for asks for one\n" +
                "src/pay/New.kt\n" +
                "  no document counts; docs_required_for asks for one\n",
            "src/pay/Card.kt",
            "src/pay/Cash.kt",
            "src/pay/New.kt",
        )
    }

    @Test
    fun `a file out of scope gets a closing line only when nothing matches`() {
        repo.write("docs/gen.md", guide("src/gen/pay/Card.kt"))
        assertDocs(
            "src/gen/pay/Card.kt\n" +
                "  docs/gen.md\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "src/gen/pay/Case.kt\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "tools/run.sh\n" +
                "  no document\n",
            "src/gen",
            "tools/run.sh",
        )
    }

    @Test
    fun `without docs_required_for nothing is in scope`() {
        repo.write("okf.yaml", CONFIG)
        assertDocs(
            "src/pay/Card.kt\n" +
                "  docs/guides/PAY.md\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "src/pay/Cash.kt\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "src/pay/New.kt\n" +
                "  no document\n",
            "src/pay",
        )
    }

    @Test
    fun `each file once and sorted by code unit, whatever the arguments`() {
        repo.write("src/pay-in/a.kt", "x\n")
        repo.write("src/pay/a.kt", "x\n")
        val asks = "  no document counts; docs_required_for asks for one\n"
        val expected = "docs/index.md\n  in the docs bundle\nempty\n  no files\nsrc/pay-in/a.kt\n${asks}src/pay/Card.kt\n  docs/guides/PAY.md\n" +
            "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\nsrc/pay/Cash.kt\n" +
            "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n${asks}src/pay/New.kt\n${asks}src/pay/a.kt\n$asks"
        assertTrue(dir.resolve("empty").mkdir())
        assertDocs(expected, "src/pay/New.kt", "src/pay", "empty", "src/pay-in", "docs/index.md", "./src/pay/", "src/../src/pay/Card.kt", "empty/")
    }

    @Test
    fun `a directory stands for the files below it that git knows and that are on disk`() {
        repo.write("src/pay/sub/Deleted.kt", "x\n")
        repo.submodule("src/pay/inner")
        repo.write(".gitignore", "build/\n")
        repo.commit("more")
        assertTrue(dir.resolve("src/pay/sub/Deleted.kt").delete())
        repo.write("src/pay/build/Out.kt", "x\n")
        repo.write("src/pay/sub/Untracked.kt", "x\n")
        val asks = "  no document counts; docs_required_for asks for one\n"
        assertDocs("src/pay/sub/Untracked.kt\n$asks", "src/pay/sub")
        assertDocs("src/pay/build\n  no files\nsrc/pay/inner\n  no files\n", "src/pay/inner", "src/pay/build")
        assertDocs("src/pay/inner/README.md\n  no document\n", "src/pay/inner/README.md")
    }

    @Test
    fun `an ignored file is not in scope, but its documents are listed`() {
        repo.write(".gitignore", "*.tmp\n")
        repo.write("src/pay/Cache.tmp", "x\n")
        repo.write("src/pay/x.tmp", "x\n")
        assertDocs(
            "src/pay/Cache.tmp\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "src/pay/gone.tmp\n" +
                "  no document counts; docs_required_for asks for one\n" +
                "src/pay/x.tmp\n" +
                "  no document\n",
            "src/pay/Cache.tmp",
            "src/pay/x.tmp",
            "src/pay/gone.tmp",
        )
    }

    @Test
    fun `links are not followed`() {
        home.resolve("outside/component").mkdirs()
        home.resolve("outside/other").mkdirs()
        symbolicLink(dir.resolve("src/alias"), home.resolve("outside"))
        repo.write("docs/component.md", guide("src/alias/component"))
        assertDocs(
            "src/alias\n  no document\nsrc/alias/component\n  docs/component.md\n" +
                "src/alias/other\n  no document counts; docs_required_for asks for one\n",
            "src/alias",
            "src/alias/component",
            "src/alias/other",
        )
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `junctions are not followed`() {
        home.resolve("outside/component").mkdirs()
        home.resolve("outside/component/A.kt").writeText("x")
        repo.write(".gitignore", "/src/alias\n")
        junction(dir.resolve("src/alias"), home.resolve("outside"))
        repo.write("docs/component.md", guide("src/alias/component"))
        assertDocs(
            "src/alias\n  no document\nsrc/alias/component\n  docs/component.md\n" +
                "src/alias/component/A.kt\n  no document counts; docs_required_for asks for one\n",
            "src/alias",
            "src/alias/component",
            "src/alias/component/A.kt",
        )
    }

    @Test
    fun `a line break in the name of a document that cannot be read is escaped`() {
        assumeFalse(WINDOWS, "no line breaks in file names on Windows")
        repo.write("docs/a\nb.md", guide("src/**"))
        val run = repo.withUnreadable("docs/a\nb.md") { repo.run("docs", "src/pay/Card.kt") }
        assertEquals(1, run.code, run.toString())
        assertTrue(run.err.matches(Regex("okf docs: cannot read docs/a\\\\u000ab\\.md: .+\n")), run.err)
    }

    @Test
    fun `a document that cannot be read stops the command before anything is printed`() {
        val run = repo.withUnreadable("docs/guides/PAY.md") { repo.run("docs", "src/pay/Card.kt") }
        assertEquals(1, run.code, run.toString())
        assertEquals("", run.out)
        assertTrue(run.err.matches(Regex("okf docs: cannot read docs/guides/PAY\\.md: .+\n")), run.err)
    }

    @Test
    fun `the root is the whole repository without the bundle`() {
        assertDocs(
            "okf.yaml\n" +
                "  no document\n" +
                "src/gen/pay/Card.kt\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "src/gen/pay/Case.kt\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "src/pay/Card.kt\n" +
                "  docs/guides/PAY.md\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "src/pay/Cash.kt\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "  no document counts; docs_required_for asks for one\n" +
                "src/pay/New.kt\n" +
                "  no document counts; docs_required_for asks for one\n" +
                "tools/run.sh\n" +
                "  no document\n",
            ".",
        )
        repo.git("rm", "-r", "-q", "--cached", ".")
        dir.resolve(".git/info").mkdirs()
        dir.resolve(".git/info/exclude").writeText("*\n")
        assertDocs(".\n  no files\n", "src/..")
    }

    @Test
    fun `paths in the bundle, and next to it`() {
        repo.write("docs-site/x.js", "x\n")
        assertDocs(
            "docs\n  in the docs bundle\ndocs-site/x.js\n  no document\ndocs/guides\n  in the docs bundle\ndocs/guides/PAY.md\n  in the docs bundle\n" +
                "docs/nope.md\n  in the docs bundle\n",
            "docs/",
            "docs-site",
            "docs/guides",
            "docs/guides/PAY.md",
            "docs/nope.md",
        )
    }

    @Test
    fun `a directory whose files are all in the bundle has no files`() {
        repo.write("okf.yaml", "${CONFIG}docs_root: area/docs\n")
        repo.write("area/docs/index.md", rootIndex())
        repo.write("area/docs/run.md", guide("tools/**"))
        assertDocs(
            "area\n  no files\narea/docs\n  in the docs bundle\ndocs/index.md\n  no document\ntools/run.sh\n  area/docs/run.md\n",
            "area",
            "area/docs",
            "docs/index.md",
            "tools",
        )
    }

    @Test
    fun `a path that does not exist is answered like a file`() {
        assertDocs(
            "gone.txt\n  no document\nsrc/pay/Cards.kt\n  docs/guides/PAY.md\n" +
                "  docs/adr/ADR-007-pay.md (does not count for docs_required_for: type is ADR)\n" +
                "src/pay/Later.kt\n  no document counts; docs_required_for asks for one\n",
            "src/pay/Later.kt",
            "src/pay/Cards.kt",
            "gone.txt",
        )
    }

    @Test
    fun `paths are relative to the repo root, not to the working directory`() {
        val expected = Run(0, "tools/run.sh\n  no document\n", "")
        assertEquals(expected, repo.runIn(dir.resolve("src"), "docs", "tools/run.sh", "--repo=.."))
        assertEquals(expected, repo.runIn(home, "docs", "--repo", dir.path, "tools"))
        assertEquals(expected, repo.runIn(home, "docs", dir.resolve("tools/run.sh").absolutePath, "--repo=${dir.path}"))
    }

    @Test
    fun `the bundle is read by the OKF version it declares`() {
        repo.write("docs/.notes/run.md", guide("tools/**"))
        assertDocs("tools/run.sh\n  no document\n", "tools")
        repo.write("docs/index.md", rootIndex("0.2"))
        assertDocs("tools/run.sh\n  docs/.notes/run.md\n", "tools")
    }

    @Test
    fun `control characters and line separators are escaped in files and documents`() {
        val (name, shown) = if (WINDOWS) "a\u2028b" to "a\\u2028b" else "a\tb\nc" to "a\\u0009b\\u000ac"
        repo.write("odd/$name.txt", "x\n")
        repo.write("docs/$name.md", guide("odd/*.txt"))
        assertDocs("odd/$shown.txt\n  docs/$shown.md\n", "odd")
    }

    @Test
    fun `a wrong path stops the command before anything is printed`() {
        assertError("a path must not be empty", "")
        assertError("'../other' is outside the repository", "../other")
        assertError("'${home.absolutePath}' is outside the repository", home.absolutePath)
        assertError("'src/*.kt' is a pattern; pass files or directories", "src/*.kt")
        assertError("'src/a\\u0007?' is a pattern; pass files or directories", "src/a\u0007?")
        assertError("'a\\u0000b' is not a valid path", "a\u0000b")
        assertEquals(Run(2, "", "okf: <path> is required for `okf docs`\n${OkfCli.USAGE}\n"), repo.run("docs"))
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Windows separators, and a drive letter in the other case`() {
        val path = dir.resolve("tools\\run.sh").absolutePath
        val other = path.first().let { if (it.isUpperCase()) it.lowercaseChar() else it.uppercaseChar() } + path.drop(1)
        assertDocs("tools/run.sh\n  no document\n", "tools\\run.sh", ".\\tools\\", path, other, path.replace('\\', '/'))
    }

    @Test
    fun `a name in the wrong case is answered like one that does not exist`() {
        val asks = "  no document counts; docs_required_for asks for one\n"
        assertDocs("SRC/pay\n  no document\nsrc/PAY\n${asks}src/pay/card.kt\n$asks", "SRC/pay", "src/PAY", "src/pay/card.kt")
    }

    private fun assertDocs(expected: String, vararg paths: String) = assertEquals(Run(0, expected, ""), repo.run("docs", *paths))

    private fun assertError(message: String, path: String) =
        assertEquals(Run(2, "", "okf docs: $message\n"), repo.run("docs", "src/pay/Card.kt", path))

    private fun adr(glob: String) =
        guide(glob, type = "ADR", extra = "tags: [pay]\nstatus: stable\nadr_status: Accepted\nadr_date: 2026-07-01\n")

    private companion object {
        const val CONFIG = "schema_version: 1\nrepo: test-repo\n"
    }
}
