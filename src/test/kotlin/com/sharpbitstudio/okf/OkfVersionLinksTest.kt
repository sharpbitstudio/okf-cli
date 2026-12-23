package com.sharpbitstudio.okf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll

class OkfVersionLinksTest {
    private val index = RepoIndex(listOf("README.md", "docs/guide.md", "docs/ok.md", "docs/a b.md", "docs/sub/x.md", "docs/.hidden/y.md", "src/App.kt"))

    @Test
    fun `links that start with a slash resolve from the bundle root in 0_3`() {
        val found = listOf("/guide.md", "/sub/", "/sub", "/", "/./", "/a%20b.md", "/%67uide.md#top", "/guide.md?x", "/sub/../guide.md", "/.hidden/y.md")
        val skipped = listOf("//host/gone.md", "/../README.md", "/../gone.md", "/sub/../../gone.md", "/%2e%2e/gone.md")
        val missing = listOf(
            "/gone.md" to "link target `/gone.md` not found (resolved against the bundle root: docs/gone.md)",
            "/gone/#top" to "link target `/gone/` not found (resolved against the bundle root: docs/gone)",
            "/README.md" to "link target `/README.md` not found (resolved against the bundle root: docs/README.md)",
            "/Guide.md" to "link target `/Guide.md` not found (resolved against the bundle root: docs/Guide.md)",
            "/docs/guide.md" to "link target `/docs/guide.md` not found (resolved against the bundle root: docs/docs/guide.md)",
            "/%00" to "link target `/\\u0000` not found (resolved against the bundle root: docs/\\u0000)",
        )
        fun check(target: String, version: OkfVersion) =
            OkfRefChecker(index, "docs", version = version).check(listOf(RefDoc("sub/x.md", "[t]($target)\n")))
        for (target in found + skipped + missing.map { it.first }) {
            assertEquals(RefCheckResult(emptyList(), 0), check(target, OkfVersion.V0_2), "0.2 $target")
        }
        for (target in found) assertEquals(RefCheckResult(emptyList(), 1), check(target, OkfVersion.V0_3), "0.3 $target")
        for (target in skipped) assertEquals(RefCheckResult(emptyList(), 0), check(target, OkfVersion.V0_3), "0.3 $target")
        for ((target, message) in missing) {
            assertEquals(RefCheckResult(listOf(RefFinding("sub/x.md", 1, message)), 1), check(target, OkfVersion.V0_3), "0.3 $target")
        }
    }

    @Test
    fun `slash links with a nested bundle, a bundle at the repository root and ignored targets`() {
        val doc = listOf(RefDoc("x.md", "[a](/) [b](/gone.md) [c](/x.md)\n"))
        fun messages(bundlePath: String, files: List<String>, ignored: (Collection<String>) -> Set<String> = { emptySet() }) =
            OkfRefChecker(RepoIndex(files), bundlePath, version = OkfVersion.V0_3, ignored = ignored).check(doc).findings.map { it.message }
        assertEquals(
            listOf("link target `/gone.md` not found (resolved against the bundle root: a/docs/gone.md)"),
            messages("a/docs", listOf("a/docs/x.md", "gone.md")),
        )
        assertEquals(listOf("link target `/gone.md` not found (resolved against the bundle root: gone.md)"), messages("", listOf("x.md")))
        assertEquals(emptyList<String>(), messages("a/docs", listOf("a/docs/x.md")) { it.filter("a/docs/gone.md"::equals).toSet() })
    }

    @Test
    fun `relative links are the same in both versions`() {
        val doc = RefDoc("sub/x.md", "[a](../guide.md) [b](../../README.md) [c](../../../out.md) [d](gone.md) [e](../.hidden/y.md) [f](https://x/gone.md)\n")
        val expected = RefCheckResult(
            listOf(RefFinding("sub/x.md", 1, "link target `gone.md` not found (resolved against the document: docs/sub/gone.md)")),
            5,
        )
        for (version in OkfVersion.entries) assertEquals(expected, OkfRefChecker(index, "docs", version = version).check(listOf(doc)))
    }

    @Test
    fun `definitions are checked on their line in 0_3`() {
        val rows = listOf(
            "[a]: gone.md" to "1 gone.md",
            "   [a]:gone.md" to "1 gone.md",
            "[a]:\tgone.md \t" to "1 gone.md",
            "[a b]: gone.md#top" to "1 gone.md",
            "[a]: <gone.md>" to "1 gone.md",
            "[a]: <gone file.md> 'T'" to "1 gone file.md",
            "[a]: gone(1).md" to "1 gone(1).md",
            "[a]: gone.md \"Title one\"" to "1 gone.md",
            "[a]: gone.md 'Title one'" to "1 gone.md",
            "[a]: gone.md (Title one)" to "1 gone.md",
            "[a]: /gone.md" to "1 /gone.md",
            "> [a]: gone.md" to "1 gone.md",
            "> > [a]: gone.md" to "1 gone.md",
            "text\n\n[a]: gone.md" to "3 gone.md",
            "> text\n>\n> [a]: gone.md" to "3 gone.md",
            "text\n> [a]: gone.md" to "2 gone.md",
            "> text\n> > [a]: gone.md" to "2 gone.md",
            "> # Heading\ntext\n> [a]: gone.md" to "3 gone.md",
            "# Heading\n[a]: gone.md" to "2 gone.md",
            "Heading\n===\n[a]: gone.md" to "3 gone.md",
            "Heading\n-\n[a]: gone.md" to "3 gone.md",
            "* * *\n[a]: gone.md" to "2 gone.md",
            "___\n[a]: gone.md" to "2 gone.md",
            "```\ntext\n```\n[a]: gone.md" to "4 gone.md",
            "[b]: ok.md\n[a]: gone.md" to "2 gone.md",
            "[a]: gone.md\n[a]: ok.md" to "1 gone.md",
            "$START\n[b]: gone.md\n$END\n[a]: gone.md" to "4 gone.md",
            "text\n$LINE\n[a]: gone.md" to "3 gone.md",
            "<!-- Links -->\n[a]: gone.md" to "2 gone.md",
            "text\n   <!-- Links --> text\n[a]: gone.md" to "3 gone.md",
            "<!--\n\n[b]: gone.md\n-->\n[a]: gone.md" to "5 gone.md",
            "<!-- text\n> [b]: gone.md\nend --> [b]: gone.md\n[a]: gone.md" to "4 gone.md",
            "> text\n<!-- Links -->\n[a]: gone.md" to "3 gone.md",
            "> <!-- Links -->\n> [a]: gone.md" to "2 gone.md",
            "> <!--\n>\n> [b]: gone.md\n> -->\n> [a]: gone.md" to "5 gone.md",
            "> <!-- unclosed\n[a]: gone.md" to "2 gone.md",
        )
        assertAll(
            rows.flatMap { (body, expected) ->
                listOf(
                    { assertEquals(emptyList<String>(), findings(body, OkfVersion.V0_2), "0.2 <$body>") },
                    { assertEquals(listOf(expected), findings(body, OkfVersion.V0_3), "0.3 <$body>") },
                )
            },
        )
    }

    @Test
    fun `lines that are not definitions`() {
        val bodies = listOf(
            "text\n[a]: gone.md", "> text\n[a]: gone.md", "> text\nlazy\n> [a]: gone.md", "> > text\n> [a]: gone.md", "> text\n===\n[a]: gone.md",
            "####### text\n[a]: gone.md", "**\n[a]: gone.md", "* - *\n[a]: gone.md",
            "- [a]: gone.md", "1. [a]: gone.md", "    [a]: gone.md", "\t[a]: gone.md", "```\n[a]: gone.md\n```",
            "[a]:\ngone.md", "[a]: ok.md\n'gone.md'", "[^a]: gone.md", "[^a]: text\n[b]: gone.md", "[ ]: gone.md", "[]: gone.md", "[a[b]]: gone.md",
            "[a] : gone.md", "[a] gone.md", "[a]: gone.md trailing", "[a]: gone.md \"T\" trailing", "[a]: gone.md \"T", "[a]: <gone.md", "[a]: gone.md)",
            "text $LINE\n[a]: gone.md", "text <!-- Links -->\n[a]: gone.md", "    <!-- Links -->\n[a]: gone.md",
            "<!-- unclosed\n\n[a]: gone.md", "<!--\n\n[a]: gone.md\n-->", "> <!-- unclosed\n>\n> [a]: gone.md",
            "[a]: gone.md $LINE", "$START\n[a]: gone.md\n$END",
            "[a]: ok.md", "[a]: <>", "[a]: #gone", "[a]: https://x/gone.md", "[a]: //x/gone.md", "[a]: /../gone.md",
        )
        assertAll(
            OkfVersion.entries.flatMap { version ->
                bodies.map { body -> { assertEquals(emptyList<String>(), findings(body, version), "${version.value} <$body>") } }
            },
        )
    }

    @Test
    fun `code spans on a definition line and in the text of a reference link are labels in 0_3`() {
        val gone = "src/Gone.kt"
        val label = "\n\n[Some  Label]: ok.md"
        val none = emptyList<String>()
        val rows = listOf(
            Triple("[`$gone`]: ok.md", listOf("1 $gone"), none),
            Triple("[a]: ok.md \"`$gone`\"", listOf("1 $gone"), none),
            Triple("[`$gone`][some label]$label", listOf("1 $gone"), none),
            Triple("[`$gone`][ SOME\tlabel ]$label", listOf("1 $gone"), none),
            Triple("[see `$gone` here][some label]$label", listOf("1 $gone"), none),
            Triple("![`$gone`][some label]$label", listOf("1 $gone"), none),
            Triple("[`$gone`][]\n\n[`$gone`]: ok.md", listOf("1 $gone", "3 $gone"), none),
            Triple("[`$gone`]\n\n[`SRC/Gone.kt`]: ok.md", listOf("1 $gone", "3 SRC/Gone.kt"), none),
            Triple("[`$gone`][l]\n\n$START\n[l]: gone.md\n$END", listOf("1 $gone"), none),
            Triple("[`$gone`]$label", listOf("1 $gone"), listOf("1 $gone")),
            Triple("[`$gone`][other]$label", listOf("1 $gone"), listOf("1 $gone")),
            Triple("[`$gone`][other][some label]$label", listOf("1 $gone"), listOf("1 $gone")),
            Triple("`$gone` [text][some label]$label", listOf("1 $gone"), listOf("1 $gone")),
            Triple("[text][some label] `$gone`$label", listOf("1 $gone"), listOf("1 $gone")),
        )
        assertAll(
            rows.flatMap { (body, v02, v03) ->
                listOf(
                    { assertEquals(v02, findings(body, OkfVersion.V0_2), "0.2 <$body>") },
                    { assertEquals(v03, findings(body, OkfVersion.V0_3), "0.3 <$body>") },
                )
            },
        )
    }

    @Test
    fun `definition is counted once and its uses are not`() {
        val doc = RefDoc("guide.md", "---\ntype: Guide\n---\n[one][a] [two][a] [a]\n\n[a]: gone.md\n[b]: /ok.md\n[c]: https://x/\n")
        val finding = RefFinding("guide.md", 6, "link target `gone.md` not found (resolved against the document: docs/gone.md)")
        assertEquals(RefCheckResult(emptyList(), 0), OkfRefChecker(index, "docs").check(listOf(doc)))
        assertEquals(RefCheckResult(listOf(finding), 2), OkfRefChecker(index, "docs", version = OkfVersion.V0_3).check(listOf(doc)))
    }

    @Test
    fun `sibling references in the text of a reference link are labels in 0_3`() {
        val doc = RefDoc("guide.md", "[`sat-a/lib/a.kt`][a] `sat-a/lib/b.kt`\n\n[a]: ok.md\n")
        fun paths(version: OkfVersion) =
            OkfRefChecker(index, "docs", externalRepos = setOf("sat-a"), version = version).siblingRefs(listOf(doc)).map { it.path }
        assertEquals(listOf("lib/a.kt", "lib/b.kt"), paths(OkfVersion.V0_2))
        assertEquals(listOf("lib/b.kt"), paths(OkfVersion.V0_3))
    }

    @Test
    fun `long definitions, labels and brackets are read in linear time and constant stack`() {
        val many = 1 shl 18
        fun definitions(line: String) = OkfMarkdown.definitions(listOf(line)).values.toList()
        withinSeconds(30) {
            onStack(512) {
                val long = "a".repeat(many)
                assertSameText(listOf(MdDefinition("a", long)), definitions("[a]: $long"))
                assertSameText(listOf(MdDefinition("a", "(b)".repeat(many))), definitions("[a]: ${"(b)".repeat(many)}"))
                assertSameText(listOf(MdDefinition(long, "x.md")), definitions("[$long]: x.md"))
                assertSameText(listOf(MdDefinition("a", "x.md")), definitions("[a]:${" ".repeat(many)}x.md${" ".repeat(many)}\"$long\"${" ".repeat(many)}"))
                val not = listOf("[a]: ${"(".repeat(many)}", "[a]: x.md${" ".repeat(many)}x", "[a]: x.md \"$long", "[".repeat(many), "[$long", "* ".repeat(many))
                for (line in not) assertEquals(emptyList<MdDefinition>(), definitions(line), line.take(20))
                for (before in listOf("* ".repeat(many), "#" + " ".repeat(many))) {
                    assertEquals(setOf(1), OkfMarkdown.definitions(listOf(before, "[a]: x.md")).keys, before.take(20))
                }
                assertEquals(setOf(2), OkfMarkdown.definitions(listOf("text", "=".repeat(many), "[a]: x.md")).keys)

                assertEquals(emptyList<IntRange>(), OkfMarkdown.references("[a][b]".repeat(many), setOf("c")))
                assertEquals(emptyList<IntRange>(), OkfMarkdown.references("[".repeat(many), setOf("c")))
                assertEquals(listOf(0..many + 4), OkfMarkdown.references("[$long][c]", setOf("c")))
                assertEquals(many, OkfMarkdown.references("[c]".repeat(2 * many), setOf("c")).size)

                val doc = RefDoc("guide.md", "[`src/Gone.kt`][a] ".repeat(many) + "\n\n[a]: ok.md\n")
                assertEquals(RefCheckResult(emptyList(), 1), OkfRefChecker(index, "docs", version = OkfVersion.V0_3).check(listOf(doc)))
            }
        }
    }

    private fun findings(body: String, version: OkfVersion): List<String> =
        OkfRefChecker(index, "docs", version = version).check(listOf(RefDoc("guide.md", body))).findings
            .map { "${it.line} ${it.message.substringAfter('`').substringBefore('`')}" }

    private companion object {
        const val START = OkfRefChecker.IGNORE_START
        const val END = OkfRefChecker.IGNORE_END
        const val LINE = OkfRefChecker.IGNORE_LINE
    }
}
