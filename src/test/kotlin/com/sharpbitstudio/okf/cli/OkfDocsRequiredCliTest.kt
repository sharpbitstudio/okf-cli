package com.sharpbitstudio.okf.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.time.Instant

class OkfDocsRequiredCliTest {
    @TempDir
    lateinit var home: File

    @TempDir
    lateinit var repo: File

    private lateinit var base: String

    @BeforeEach
    fun setUp() {
        val empty = home.resolve("empty").apply { writeText("") }
        git("init", "-q", "-b", "main")
        listOf(
            "user.name" to "t",
            "user.email" to "t@t",
            "commit.gpgsign" to "false",
            "core.autocrlf" to "false",
            "core.fsmonitor" to "false",
            "core.hooksPath" to home.resolve("no-hooks").path,
            // The tool's own git calls inherit the global config: keep ignore rules and attributes (filters) repo-only.
            "core.excludesFile" to empty.path,
            "core.attributesFile" to empty.path,
        ).forEach { (key, value) -> git("config", key, value) }
        write("okf.yaml", "$CONFIG$KEYS")
        write("docs/index.md", "---\nokf_version: \"0.3\"\n---\n# Docs\n")
        write("docs/app.md", guide("src/main/app/**"))
        write("src/main/app/App.kt", "class App\n")
        write("src/main/old/Old.kt", "class Old\n")
        commit("base")
        base = git("rev-parse", "HEAD")
        git("checkout", "-q", "-b", "feature/x")
    }

    @Test
    fun `a new package without a document fails`() {
        write("src/main/pay/Card.kt", "class Card\n")
        write("src/main/pay/Cash.kt", "class Cash\n")
        write("src/main/pay/package-info.java", "package pay;\n")
        commit("add pay")
        val finding = "src/main/pay/: 2 new files that no document covers (Card.kt, Cash.kt) — add them to the `code_paths` of the document " +
            "that describes them, or write one"
        assertEquals(Run(1, "", "okf impact found 1 problem(s):\n  - $finding\n"), impact("--impact-strict"))
        assertEquals(
            Run(
                0,
                summary(3, 1, "0 impacted (0 updated, 0 acknowledged, 0 NOT UPDATED)", "2 files (0 covered, 0 acknowledged, 2 WITHOUT A DOCUMENT)"),
                warnings(finding),
            ),
            impact(),
        )

        write("docs/pay.md", guide("src/main/pay/**"))
        commit("document pay")
        assertEquals(
            Run(
                0,
                "[updated] docs/pay.md <- src/main/pay/Card.kt, src/main/pay/Cash.kt, src/main/pay/package-info.java\n" +
                    summary(3, 2, "1 impacted (1 updated, 0 acknowledged, 0 NOT UPDATED)", "2 files (2 covered, 0 acknowledged, 0 WITHOUT A DOCUMENT)"),
                "",
            ),
            impact("--impact-strict"),
        )
    }

    @Test
    fun `a new class in a covered package behaves as without the keys`() {
        write("src/main/app/More.kt", "class More\n")
        commit("add More")
        val run = impact("--impact-strict")
        write("okf.yaml", CONFIG)
        assertEquals(impact("--impact-strict"), run)
        assertEquals(1, run.code)
        assertTrue(
            run.err.startsWith("[NOT UPDATED] docs/app.md <- src/main/app/More.kt\nokf impact found 1 problem(s):\n  - docs/app.md: not updated"),
            run.err,
        )
    }

    @Test
    fun `a document with an empty body does not count`() {
        write("src/main/pay/Card.kt", "class Card\n")
        write("docs/pay.md", guide("src/main/pay/**", body = "# Pay\n\n<!-- to do -->\n"))
        commit("add pay")
        assertEquals(
            Run(
                1,
                "[updated] docs/pay.md <- src/main/pay/Card.kt\n",
                "okf impact found 1 problem(s):\n  - src/main/pay/: 1 new file that no document covers (Card.kt) — add it to the `code_paths` of " +
                    "the document that describes it, or write one; `docs/pay.md` matches but does not count: the body has no text\n",
            ),
            impact("--impact-strict"),
        )
    }

    @Test
    fun `an ADR alone does not count`() {
        write("src/main/pay/Card.kt", "class Card\n")
        write(
            "docs/adr/ADR-001-pay.md",
            "---\ntype: ADR\ntitle: Pay\ndescription: When\ntags: [pay]\nstatus: stable\nadr_status: Accepted\nadr_date: 2026-07-01\n" +
                "code_paths: [\"src/main/pay/**\"]\n---\n# Pay\n\ntext\n",
        )
        commit("add pay")
        assertEquals(
            Run(
                1,
                "[updated] docs/adr/ADR-001-pay.md <- src/main/pay/Card.kt\n",
                "okf impact found 1 problem(s):\n  - src/main/pay/: 1 new file that no document covers (Card.kt) — add it to the `code_paths` of " +
                    "the document that describes it, or write one; `docs/adr/ADR-001-pay.md` matches but does not count: type is ADR\n",
            ),
            impact("--impact-strict"),
        )
    }

    @Test
    fun `a changed old file needs a document or a trailer`() {
        write("src/main/old/Old.kt", "class Old2\n")
        commit("change Old")
        val finding = "src/main/old/: 1 changed file that no document covers (Old.kt) — document it, or add a commit trailer " +
            "`Docs-Impact: undocumented — <why>`"
        assertEquals(Run(1, "", "okf impact found 1 problem(s):\n  - $finding\n"), impact("--impact-strict"))

        git("commit", "-q", "--allow-empty", "-m", "note\n\nDocs-Impact: undocumented — a rename inside the file")
        val sha = git("rev-parse", "HEAD").take(7)
        assertEquals(
            Run(
                0,
                "[no document, acknowledged: $sha] src/main/old/Old.kt\n" +
                    summary(1, 1, "0 impacted (0 updated, 0 acknowledged, 0 NOT UPDATED)", "1 files (0 covered, 1 acknowledged, 0 WITHOUT A DOCUMENT)"),
                "",
            ),
            impact("--impact-strict"),
        )

        write("src/main/old/Old.kt", "class Old3\n")
        val partly = "src/main/old/: 1 changed file that no document covers (Old.kt), acknowledged by commit $sha only for the changes it " +
            "could see — document it, or add a commit trailer `Docs-Impact: undocumented — <why>`"
        assertEquals(warnings(partly), impact().err)
    }

    @Test
    fun `an edit made only while resolving a merge is not seen when a normal commit also touched the file`() {
        write("src/main/old/Old.kt", "class Old2\n")
        commit("change Old\n\nDocs-Impact: undocumented — small fix")
        val sha = git("rev-parse", "HEAD").take(7)
        git("checkout", "-q", "main")
        write("notes.txt", "main moves on\n")
        commit("main")
        git("checkout", "-q", "feature/x")
        git("merge", "-q", "--no-ff", "--no-commit", "main")
        write("src/main/old/Old.kt", "class Old3\n")
        commit("merge main with an edit of Old")
        val run = run("impact", "--base=main", "--impact-strict")
        assertEquals(0, run.code, run.toString())
        assertTrue(run.out.startsWith("[no document, acknowledged: $sha] src/main/old/Old.kt\n"), run.out)
    }

    @Test
    fun `deleted files, submodules and ignored files are not in scope, an untracked file is new`() {
        assertTrue(repo.resolve("src/main/old/Old.kt").delete())
        write("src/main/sub/README.md", "inner\n")
        git("-C", "src/main/sub", "init", "-q")
        git("-C", "src/main/sub", "add", "README.md")
        git("-C", "src/main/sub", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false", "commit", "-q", "-m", "inner")
        write(".gitignore", "/src/main/gen/\n")
        write("src/main/gen/Gen.kt", "class Gen\n")
        commit("delete Old, add a submodule")
        assertEquals(
            Run(0, summary(3, 1, "0 impacted (0 updated, 0 acknowledged, 0 NOT UPDATED)", "0 files (0 covered, 0 acknowledged, 0 WITHOUT A DOCUMENT)"), ""),
            impact("--impact-strict"),
        )

        write("src/main/new/New.kt", "class New\n")
        val run = impact("--impact-strict")
        assertEquals(1, run.code, run.toString())
        assertTrue("  - src/main/new/: 1 new file that no document covers (New.kt) — " in run.err, run.err)
    }

    @Test
    fun `a moved file is new`() {
        repo.resolve("src/main/moved").mkdirs()
        git("mv", "src/main/old/Old.kt", "src/main/moved/Old.kt")
        commit("move Old\n\nDocs-Impact: undocumented — only a move")
        val run = impact("--impact-strict")
        assertEquals(1, run.code, run.toString())
        assertTrue(run.err.startsWith("okf impact found 1 problem(s):\n  - src/main/moved/: 1 new file that no document covers (Old.kt) — "), run.err)
    }

    @Test
    fun `annotations point at the first file, and the warning line is printed under GitHub Actions too`() {
        write("src/main/pay/Cash,1.kt", "class Cash\n")
        write("src/main/pay/Zero.kt", "class Zero\n")
        write("src/main/app/App.kt", "class App2\n")
        commit("add pay")
        val finding = "src/main/pay/: 2 new files that no document covers (Cash,1.kt, Zero.kt) — add them to the `code_paths` of the document that " +
            "describes them, or write one"
        val lenient = impact(githubActions = true)
        assertTrue("::warning file=src/main/pay/Cash%2C1.kt,line=1,title=OKF docs impact::$finding\n" in lenient.out, lenient.out)
        assertTrue("::warning file=docs/app.md,line=1,title=OKF docs impact::not updated" in lenient.out, lenient.out)
        assertEquals(
            "[NOT UPDATED] docs/app.md <- src/main/app/App.kt\nOKF IMPACT WARNING: $finding\nOKF IMPACT: 2 finding(s); --impact-strict fails on them.\n",
            lenient.err,
        )
        val strict = impact("--impact-strict", githubActions = true)
        assertEquals(1, strict.code, strict.toString())
        assertTrue("::error file=src/main/pay/Cash%2C1.kt,line=1,title=OKF docs impact::$finding\n" in strict.out, strict.out)
    }

    @Test
    fun `a line break in a file name is escaped`() {
        assumeFalse(System.getProperty("os.name").startsWith("Windows"), "no line breaks in file names on Windows")
        write("okf.yaml", "${CONFIG}docs_required_for: [\"src/main/**/*.kt\"]\n") // A final `**` does not match a path with a line break.
        write("src/main/pay/a\nb.kt", "class A\n")
        commit("add pay")
        val run = impact(githubActions = true)
        val finding = "src/main/pay/: 1 new file that no document covers (a\\u000ab.kt) — add it to the `code_paths` of the document that " +
            "describes it, or write one"
        assertTrue("::warning file=src/main/pay/a%0Ab.kt,line=1,title=OKF docs impact::$finding\n" in run.out, run.out)
        assertEquals(warnings(finding), run.err)
    }

    @Test
    fun `the summary has one form with the keys, and nothing changed stays`() {
        val against = "merge-base ${base.take(7)} with ${base.take(7)}"
        assertEquals(Run(0, "okf impact: nothing changed since $against.\n", ""), impact())

        write("docs/app.md", guide("src/main/app/**", extra = "status: deprecated\n"))
        write("notes.txt", "x\n")
        commit("deprecate app")
        val none = "0 impacted (0 updated, 0 acknowledged, 0 NOT UPDATED)"
        val files = "0 files (0 covered, 0 acknowledged, 0 WITHOUT A DOCUMENT)"
        assertEquals(Run(0, summary(1, 0, none, files, "; 1 deprecated skipped"), ""), impact("--impact-strict"))

        write("okf.yaml", CONFIG)
        assertEquals(
            Run(0, "okf impact: 0 documents with code_paths — nothing to match (2 changed files outside docs/ since $against).\n", ""),
            impact("--impact-strict"),
        )
    }

    @Test
    fun `without the keys files without a document are not reported`() {
        write("okf.yaml", CONFIG)
        write("src/main/pay/Card.kt", "class Card\n")
        write("src/main/old/Old.kt", "class Old2\n")
        commit("no keys")
        val run = impact("--impact-strict")
        assertEquals(0, run.code, run.toString())
        assertTrue(run.out.endsWith("; 1 documents with code_paths, 0 impacted (0 updated, 0 acknowledged, 0 NOT UPDATED).\n"), run.out)
        assertEquals(Run(0, "$CHECK_OK\n", ""), check())
    }

    @Test
    fun `check counts files without a document, and passes under every strict flag`() {
        assertEquals(
            Run(
                0,
                "OKF INFO: 1 of 2 files under docs_required_for have no document; okf impact asks for one when such a file changes.\n$CHECK_OK\n",
                "",
            ),
            check(),
        )
        write(".gitignore", "/src/main/gen/\n")
        write("src/main/gen/Gen.kt", "class Gen\n")
        write("src/main/pay/package-info.java", "package pay;\n")
        write("src/main/pay/Card.kt", "class Card\n")
        assertTrue(check().out.startsWith("OKF INFO: 2 of 3 files under docs_required_for "), check().out)
        assertTrue(repo.resolve("src/main/pay/Card.kt").delete())
        assertTrue(repo.resolve("src/main/old/Old.kt").delete())
        assertEquals(Run(0, "$CHECK_OK\n", ""), check())
    }

    @Test
    fun `check reports a glob that matches no file, not an exception that matches none`() {
        write(
            "okf.yaml",
            "${CONFIG}docs_required_for: [\"src/main/**\", \"lib/**\", \"src/main/old/**\"]\n" +
                "docs_required_except: [\"src/main/old/**\", \"no/**\"]\n",
        )
        val run = check()
        assertEquals(Run(1, "", "okf check found 1 problem(s):\n  - okf.yaml: docs_required_for 'lib/**' matches no file in the repo\n"), run)
    }

    @Test
    fun `check prints the info line also when it fails, and its problem after the others`() {
        write("okf.yaml", "${CONFIG}docs_required_for: [\"src/main/**\", \"lib/**\"]\n")
        write("docs/notes.md", "# no frontmatter\n")
        assertEquals(
            Run(
                1,
                "OKF INFO: 1 of 2 files under docs_required_for have no document; okf impact asks for one when such a file changes.\n",
                "okf check found 2 problem(s):\n  - notes.md: no frontmatter (strict mode: every non-reserved .md must be migrated)\n" +
                    "  - okf.yaml: docs_required_for 'lib/**' matches no file in the repo\n",
            ),
            check(),
        )
        val lenient = run("check")
        assertTrue(
            lenient.out.startsWith("OKF INFO: 1 files not yet migrated (no frontmatter); --strict makes them failures.\nOKF INFO: 1 of 2 files under "),
            lenient.out,
        )
    }

    @Test
    fun `an invalid key stops every command with exit 2`() {
        write("okf.yaml", "${CONFIG}docs_required_except: 5\n")
        val message = "okf.yaml: `docs_required_except` is only allowed together with a non-empty `docs_required_for`"
        listOf("index", "check", "impact").forEach { assertEquals(Run(2, "", "okf $it: $message\n"), run(it)) }
        assertFalse(repo.resolve("docs/adr/index.md").exists())
    }

    private fun impact(vararg args: String, githubActions: Boolean = false) = run("impact", "--base=$base", *args, githubActions = githubActions)

    private fun check() = run("check", "--strict", "--refs-strict", "--code-paths-required")

    private fun warnings(finding: String) = "OKF IMPACT WARNING: $finding\nOKF IMPACT: 1 finding(s); --impact-strict fails on them.\n"

    private fun summary(changed: Int, documents: Int, impacted: String, required: String, end: String = "") =
        "okf impact: $changed changed files outside docs/ since merge-base ${base.take(7)} with ${base.take(7)}; " +
            "$documents documents with code_paths, $impacted; docs required for $required$end.\n"

    private fun guide(glob: String, extra: String = "", body: String = "# Guide\n\ntext\n") =
        "---\ntype: Guide\ntitle: T\ndescription: D\n${extra}code_paths: [\"$glob\"]\n---\n$body"

    private data class Run(val code: Int, val out: String, val err: String)

    private fun run(vararg args: String, githubActions: Boolean = false): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = OkfCli(PrintStream(out, true, Charsets.UTF_8), PrintStream(err, true, Charsets.UTF_8), githubActions, now = { NOW })
            .run(args.toList() + "--repo=${repo.path}", cwd = repo)
        fun text(stream: ByteArrayOutputStream) = stream.toString(Charsets.UTF_8).replace("\r\n", "\n")
        return Run(code, text(out), text(err))
    }

    private fun write(path: String, text: String) {
        repo.resolve(path).apply { parentFile.mkdirs() }.writeText(text)
    }

    private fun commit(message: String) {
        git("add", "-A")
        git("commit", "-q", "-m", message)
    }

    private fun git(vararg args: String): String {
        val process = ProcessBuilder(listOf("git") + args).directory(repo).redirectErrorStream(true)
            .apply {
                environment()["GIT_CONFIG_GLOBAL"] = home.resolve("empty").path
                environment()["GIT_CONFIG_NOSYSTEM"] = "1"
            }
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.joinToString(" ")} failed: $output" }
        return output.trim()
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-09-25T00:00:00Z")
        const val CONFIG = "schema_version: 1\nrepo: test-repo\n"
        const val KEYS = "docs_required_for: [\"src/main/**\"]\ndocs_required_except: [\"**/package-info.java\"]\n"
        const val CHECK_OK = "okf check OK: 1 documents with frontmatter validated, 0 code references resolved."
    }
}
