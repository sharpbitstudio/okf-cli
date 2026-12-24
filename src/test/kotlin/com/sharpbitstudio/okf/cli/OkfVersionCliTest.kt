package com.sharpbitstudio.okf.cli

import com.sharpbitstudio.okf.symbolicLink
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.time.Instant

class OkfVersionCliTest {
    @TempDir
    lateinit var home: File

    @TempDir
    lateinit var repo: File

    private val outside get() = home.resolve("outside")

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
        write("okf.yaml", CONFIG + SATELLITES)
        write("on", "1\n")
        write("src/App.kt", "class App\n")
        write(
            "docs/adr/ADR-001-old.md",
            "---\ntype: ADR\ntitle: Old\ndescription: When\ntags: app\nstatus: deprecated\nadr_status: Superseded\n" +
                "superseded_by: /adr/ADR-002-new.md\nadr_date: 2026-07-01\n---\n# Old\n",
        )
        write(
            "docs/adr/ADR-002-new.md",
            "---\ntype: ADR\ntitle: 1.10\ndescription: When\ntags: [app]\nstatus: stable\nadr_status: Accepted\n" +
                "adr_date: 2026-07-02\ncode_paths: [\"src/**\"]\n---\n# New\n",
        )
        write("docs/features/pay.md", "---\ntype: Feature Record\ntitle: Pay\ntags: card,cash\ncode_paths: [on]\n---\n# Pay\n")
        write("docs/features/.wip.md", "---\ntype: Blog\ntitle: Wip\n---\n# Wip\n")
        write("docs/.drafts/idea.md", "---\ntype: Blog\ncode_paths: [\"src/**\"]\n---\n# Idea\n")
        write(
            "docs/guide.md",
            "---\ntype: Guide\ngenerated: { by: me, at: 2026-09-21 }\n---\n# Guide\n\n[Pay](/features/pay.md) [new][new]\n\n[new]: /adr/ADR-002-new.md\n",
        )
        rootIndex("0.3")
    }

    @Test
    fun `check passes with all strict flags in 0_3`() {
        assertEquals(Run(0, "", ""), run("index"))
        assertEquals(Run(0, "okf check OK: 4 documents with frontmatter validated, 2 code references resolved.\n", ""), strictCheck())

        write("docs/guide.md", "---\ntype: Guide\n---\n# Guide\n\n[gone](/gone.md)\n")
        assertEquals(
            listOf(
                "okf check found 1 problem(s):",
                "  - guide.md:6: link target `/gone.md` not found (resolved against the bundle root: docs/gone.md)",
            ),
            strictCheck().err.trim().lines(),
        )
    }

    @Test
    fun `check of the same files in 0_2`() {
        rootIndex("0.2")
        repo.resolve("docs/guide.md").appendText("[gone](/gone.md)\n")
        val tags = "ADR requires `tags` as a non-empty YAML list of strings (e.g. tags: [grpc, security]), got 'app'"
        val notAType = "type 'Blog' is not in the taxonomy [ADR, Convention, Feature Record, Guide, Plan, Product Spec, Risk Register, Satellite Note]"
        assertEquals(
            listOf(
                "okf check found 10 problem(s):",
                "  - .drafts/idea.md: $notAType",
                "  - adr/ADR-001-old.md: $tags",
                "  - adr/ADR-001-old.md: superseded_by '/adr/ADR-002-new.md' must be a relative path (e.g. ./ADR-NNN-....md)",
                "  - features/.wip.md: $notAType",
                "  - features/pay.md: code_paths[0] must be a non-empty string, got 'true'",
                "  - guide.md: generated.at '2026-09-21' must be an ISO-8601 datetime with offset or Z (e.g. 2026-09-25T00:00:00Z); " +
                    "a date alone is not accepted",
                "  - index.md: bundle-root index.md frontmatter may only hold okf_version, found also: [description]",
                "  - adr/index.md: missing — run okf index",
                "  - features/index.md: missing — run okf index",
                "  - index.md: the Repos section needs one `<!-- okf:repos-start -->` line followed by one `<!-- okf:repos-end -->` line " +
                    "(found 2 start / 2 end marker line(s)) — add them, then run okf index",
            ),
            strictCheck().err.trim().lines(),
        )
    }

    @Test
    fun `check reports what the 0_3 reader rejects in a root index that declares 0_3`() {
        write("okf.yaml", CONFIG)
        write("docs/index.md", rootIndexText("0.3", extra = "x: !!bool yes\n"))
        assertEquals(Run(0, "", ""), run("index"))
        assertEquals(
            listOf(
                "okf check found 1 problem(s):",
                "  - index.md: frontmatter YAML does not parse: value does not match its explicit tag (For input string: \"yes\")",
            ),
            strictCheck().err.trim().lines(),
        )
    }

    @Test
    fun `index in 0_3`() {
        assertEquals(Run(0, "", ""), run("index"))
        assertEquals(
            listOf(
                "* [ADR-002 — 1.10](./ADR-002-new.md) - When `tags: app`",
                "* [ADR-001 — Old](./ADR-001-old.md) - When `tags: app` → [ADR-002](./ADR-002-new.md)",
            ),
            entries("docs/adr/index.md"),
        )
        assertEquals(listOf("* [Pay](./pay.md) - `tags: card,cash`"), entries("docs/features/index.md"))
        val block = "<!-- GENERATED by okf index from okf.yaml satellites — do not edit by hand. -->\n\n" +
            "* [sibling-repo](https://x/sibling-repo/blob/main/docs/index.md) - The sibling\n"
        assertEquals(rootIndexText("0.3", FRONTMATTER_MARKERS, block), read("docs/index.md"))
    }

    @Test
    fun `index of the same files in 0_2`() {
        rootIndex("0.2")
        assertEquals(
            Run(
                1,
                "",
                "okf index: index.md: the Repos section needs one `<!-- okf:repos-start -->` line followed by one `<!-- okf:repos-end -->` line " +
                    "(found 2 start / 2 end marker line(s))\n",
            ),
            run("index"),
        )
        assertFalse(repo.resolve("docs/adr/index.md").exists())

        write("docs/index.md", rootIndexText("0.2", extra = ""))
        assertEquals(Run(0, "", ""), run("index"))
        assertEquals(
            listOf(
                "* [ADR-002 — 1.1](./ADR-002-new.md) - When `tags: app`",
                "* [ADR-001 — Old](./ADR-001-old.md) - When `tags: app` → [ADR-002](/adr/ADR-002-new.md)",
            ),
            entries("docs/adr/index.md"),
        )
        assertEquals(listOf("* [Wip](./.wip.md)", "* [Pay](./pay.md) - `tags: card, cash`"), entries("docs/features/index.md"))
    }

    @Test
    fun `impact by version`() {
        git("add", "-A")
        git("commit", "-q", "-m", "base")
        write("on", "2\n")
        write("src/App.kt", "class App2\n")
        fun impacted(version: String): List<String> {
            rootIndex(version)
            val run = run("impact", "--base=HEAD")
            assertEquals(0, run.code, run.toString())
            assertTrue("; 2 documents with code_paths, 2 impacted (" in run.out, run.out)
            return run.err.lines().filter { it.startsWith("[NOT UPDATED]") }
        }
        val adr = "[NOT UPDATED] docs/adr/ADR-002-new.md <- src/App.kt"
        assertEquals(listOf("[NOT UPDATED] docs/.drafts/idea.md <- src/App.kt", adr), impacted("0.2"))
        assertEquals(listOf(adr, "[NOT UPDATED] docs/features/pay.md <- on"), impacted("0.3"))
    }

    @Test
    fun `index stops at a linked ADR index in 0_3 before it reads a document`() {
        val sentinel = sentinel()
        symbolicLink(repo.resolve("docs/adr/index.md"), sentinel)
        write("docs/adr/ADR-003-broken.md", "---\ntype: [\n---\n")
        assertIndexStops("adr/index.md")
    }

    @Test
    fun `index stops at a dangling features index in 0_3 and does not create its target`() {
        outside.mkdirs()
        symbolicLink(repo.resolve("docs/features/index.md"), outside.resolve("gone.md"))
        assertIndexStops("features/index.md")
    }

    @Test
    fun `index stops at a linked root index in 0_3, with and without satellites`() {
        val target = sentinel(read("docs/index.md"))
        repo.resolve("docs/index.md").delete()
        symbolicLink(repo.resolve("docs/index.md"), target)
        assertIndexStops("index.md")
        write("okf.yaml", CONFIG)
        assertIndexStops("index.md")
        assertTrue("  - index.md is a symbolic link — replace it with a regular file\n" in run("check").err)
    }

    @Test
    fun `index writes through links in 0_2`() {
        val adrIndex = sentinel()
        symbolicLink(repo.resolve("docs/adr/index.md"), adrIndex)
        val rootIndex = outside.resolve("root.md").apply { writeText(rootIndexText("0.2", extra = "")) }
        repo.resolve("docs/index.md").delete()
        symbolicLink(repo.resolve("docs/index.md"), rootIndex)
        assertEquals(Run(0, "", ""), run("index"))
        assertTrue("* [ADR-002 — 1.1]" in adrIndex.readText())
        assertTrue("* [sibling-repo]" in rootIndex.readText())
    }

    @Test
    fun `linked directory gets an index only in 0_2`() {
        write("okf.yaml", CONFIG)
        val adr = outside.resolve("adr")
        assertTrue(repo.resolve("docs/adr").copyRecursively(adr) && repo.resolve("docs/adr").deleteRecursively())
        symbolicLink(repo.resolve("docs/adr"), adr)
        assertEquals(Run(0, "", ""), run("index"))
        assertFalse(adr.resolve("index.md").exists())
        assertTrue(repo.resolve("docs/features/index.md").exists())

        rootIndex("0.2")
        assertEquals(Run(0, "", ""), run("index"))
        assertTrue(adr.resolve("index.md").exists())
    }

    private fun assertIndexStops(path: String) {
        val before = snapshot()
        assertEquals(Run(1, "", "okf index: $path is a symbolic link — replace it with a regular file\n"), run("index"))
        assertEquals(before, snapshot())
    }

    private fun sentinel(text: String = "sentinel\n") = outside.resolve("sentinel.md").apply { parentFile.mkdirs() }.apply { writeText(text) }

    private fun snapshot(): Map<String, String?> =
        (repo.resolve("docs").walkTopDown() + outside.walkTopDown()).associate { it.path to if (it.isFile) it.readText() else null }

    private fun strictCheck() = run("check", "--strict", "--refs-strict", "--code-paths-required")

    private fun entries(path: String) = read(path).lines().filter { it.startsWith("* ") }

    private fun rootIndex(version: String) = write("docs/index.md", rootIndexText(version))

    private fun rootIndexText(version: String, extra: String = FRONTMATTER_MARKERS, block: String = "") =
        "---\nokf_version: \"$version\"\n$extra---\n# Docs\n\n## Repos\n\n<!-- okf:repos-start -->\n$block<!-- okf:repos-end -->\n"

    private data class Run(val code: Int, val out: String, val err: String)

    private fun run(vararg args: String): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = OkfCli(PrintStream(out, true, Charsets.UTF_8), PrintStream(err, true, Charsets.UTF_8), githubActions = false, now = { NOW })
            .run(args.toList() + "--repo=${repo.path}", cwd = repo)
        fun text(stream: ByteArrayOutputStream) = stream.toString(Charsets.UTF_8).replace("\r\n", "\n")
        return Run(code, text(out), text(err))
    }

    private fun read(path: String) = repo.resolve(path).readText()

    private fun write(path: String, text: String) {
        repo.resolve(path).apply { parentFile.mkdirs() }.writeText(text)
    }

    private fun git(vararg args: String) {
        val process = ProcessBuilder(listOf("git") + args).directory(repo).redirectErrorStream(true)
            .apply {
                environment()["GIT_CONFIG_GLOBAL"] = home.resolve("empty").path
                environment()["GIT_CONFIG_NOSYSTEM"] = "1"
            }
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.joinToString(" ")} failed: $output" }
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-09-25T00:00:00Z")
        const val CONFIG = "schema_version: 1\nrepo: test-repo\nindex_command: okf index\nexternal_repos: [sibling-repo]\n"
        const val SATELLITES =
            "satellites:\n  - repo: sibling-repo\n    description: The sibling\n    index: https://x/sibling-repo/blob/main/docs/index.md\n"
        const val FRONTMATTER_MARKERS = "description: |\n  <!-- okf:repos-start -->\n  <!-- okf:repos-end -->\n"
    }
}
