package com.sharpbitstudio.okf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll

class OkfCoverageTest {
    @Test
    fun `scope is what the globs match without the exceptions, outside the docs bundle`() {
        val plain = coverage(requiredFor = listOf("src/main/**", "docs-site/**", "**/*.kts"))
        val paths = listOf("src/main/A.kt", "src/test/A.kt", "docs/build.kts", "docs-site/x.js", "build.kts", "src/main/gen/B.kt")
        assertEquals(listOf("src/main/A.kt", "docs-site/x.js", "build.kts", "src/main/gen/B.kt"), paths.filter(plain::requiresDocument))
        val except = coverage(requiredFor = listOf("src/main/**"), requiredExcept = listOf("**/gen/**", "**/package-info.java"))
        assertEquals(
            listOf("src/main/A.kt"),
            listOf("src/main/A.kt", "src/main/gen/B.kt", "src/main/a/package-info.java").filter(except::requiresDocument),
        )
        assertFalse(coverage(requiredFor = emptyList()).requiresDocument("src/main/A.kt"))
    }

    @Test
    fun `a glob is unmatched when it matches no file outside the bundle, exceptions left aside`() {
        val coverage = coverage(requiredFor = listOf("src/**", "gone/**", "docs/**", "gen/**"), requiredExcept = listOf("gen/**"))
        assertEquals(listOf("gone/**", "docs/**"), coverage.unmatched(listOf("src/A.kt", "docs/a.md", "gen/B.kt")))
    }

    @Test
    fun `a complete document covers the files its globs match`() {
        OkfVersion.entries.forEach { version ->
            val coverage = coverage(document(), version = version)
            assertTrue(coverage.isCovered(FILE), "$version")
            assertFalse(coverage.isCovered("src/other/B.kt"), "$version")
            assertEquals(emptyList<OkfCoverage.NearMiss>(), coverage.nearMisses(FILE), "$version")
        }
    }

    @Test
    fun `status draft and deprecated do not count, stable, an unknown one and none do`() {
        assertReason("status is draft", document(extra = "status: draft\n"))
        assertReason("status is deprecated", document(extra = "status: deprecated\n"))
        listOf("status: stable\n", "status: other\n", "status:\n", "").forEach { assertReason(null, document(extra = it)) }
    }

    @Test
    fun `each built-in type`() {
        val expected = mapOf("ADR" to "type is ADR", "Plan" to "type is Plan", "Risk Register" to "type is Risk Register")
        OkfFrontmatter.TYPES.forEach { assertReason(expected[it], document(type = it)) }
        assertReason(null, document(type = "Runbook"))
    }

    @Test
    fun `a missing or blank type`() {
        listOf(null, "", "\"  \"", "null").forEach { assertReason("type is missing", document(type = it)) }
    }

    @Test
    fun `a file named like an ADR`() {
        assertReason("it is named like an ADR", document(), path = "adr/ADR-007-cache.md")
        assertReason("type is ADR", document(type = "ADR"), path = "adr/ADR-007-cache.md")
        listOf("ADR-007-cache.md", "adr/README.md", "adr/ADR-07-cache.md", "guides/adr/ADR-007-cache.md").forEach {
            assertReason(null, document(), path = it)
        }
    }

    @Test
    fun `title and description have to be strings with text`() {
        listOf(null, "", "null", "\"\"", "\" \"", "[]", "{}", "[a]", "12", "1.5", "true").forEach {
            assertReason("title is missing or not a string", document(title = it))
            assertReason("description is missing or not a string", document(description = it))
        }
        assertReason(null, document(title = "\"12\"", description = "2026-01-01"))
    }

    @Test
    fun `the first failed condition is the reason`() {
        val bare = "title:\ndescription:\n"
        assertReason("status is draft", "---\nstatus: draft\n$bare$GLOBS---\n")
        assertReason("type is missing", "---\n$bare$GLOBS---\n", path = "adr/ADR-001-a.md")
        assertReason("it is named like an ADR", "---\ntype: Guide\n$bare$GLOBS---\n", path = "adr/ADR-001-a.md")
        assertReason("title is missing or not a string", "---\ntype: Guide\n$bare$GLOBS---\n")
        assertReason("description is missing or not a string", "---\ntype: Guide\ntitle: T\n$GLOBS---\n")
        assertReason("the body has no text", "---\ntype: Guide\ntitle: T\ndescription: D\n$GLOBS---\n")
    }

    @Test
    fun `CRLF documents are read like LF ones`() {
        assertReason(null, document().replace("\n", "\r\n"))
        assertReason("the body has no text", document(body = "# T\n\n<!-- a\nb -->\n").replace("\n", "\r\n"))
        assertReason(null, document(body = "```\nx\n```\n").replace("\n", "\r\n"))
    }

    @Test
    fun `documents that take no part are not near misses either`() {
        listOf(
            "# no frontmatter\n",
            "---\ntype: [\n$GLOBS---\ntext\n",
            document(globs = null),
            document(globs = "[]"),
            document(globs = "src/**"),
            document(globs = "[\"src/**\", 5]"),
            document(globs = "[\"src/{a\"]"),
        ).forEach { text ->
            val coverage = coverage(text)
            assertFalse(coverage.isCovered(FILE), text)
            assertEquals(emptyList<OkfCoverage.NearMiss>(), coverage.nearMisses(FILE), text)
        }
        assertTrue(coverage(document(globs = "[\"src/{a\", \"src/**\"]")).isCovered(FILE), "an invalid glob matches nothing, the others count")
    }

    @Test
    fun `near misses are listed by path, next to a document that counts`() {
        val coverage = OkfCoverage(
            listOf("src/**"),
            emptyList(),
            "documentation",
            listOf(
                RefDoc("z.md", document(type = "Plan")),
                RefDoc("a.md", document(extra = "status: draft\n")),
                RefDoc("m.md", document()),
                RefDoc("other.md", document(type = "Plan", globs = "[\"lib/**\"]")),
            ),
        )
        assertTrue(coverage.isCovered(FILE))
        assertEquals(
            listOf(OkfCoverage.NearMiss("documentation/a.md", "status is draft"), OkfCoverage.NearMiss("documentation/z.md", "type is Plan")),
            coverage.nearMisses(FILE),
        )
    }

    @Test
    fun `bodies with text`() {
        listOf(
            "text",
            "# Title\n\ntext\n",
            "- a",
            "- #tag",
            "-# x",
            "1.# x",
            "1234567890. # x",
            "-     # indented code",
            "    - # indented code",
            "> a",
            "| 1 |",
            "é",
            "字",
            "\uD835\uDC00", // A letter outside the BMP.
            "#no heading",
            "####### seven",
            "    # indented code",
            "Title\n=====",
            "```\ncode\n```",
            "```\n# comment\n```",
            "~~~\n<!-- a -->\n~~~",
            "```\n<!--\n```\n\ntext",
            "> ```\n> code\n> ```",
            "> ```\ntext",
            "a <!-- b -->",
            "<!-- b --> a",
            "<!-- a --> b <!-- c -->",
            "<!-- a\nb --> c",
            "<!--> a",
            "<!---> a",
            "<!-- a -->    # indented code",
            "#<!-- a -->b",
            "<!-- a\n```\nb -->\ntext",
        ).forEach { assertTrue(OkfCoverage.hasText(it), it) }
    }

    @Test
    fun `bodies without text`() {
        listOf(
            "",
            "\n \n\t\n",
            "# Title",
            "# Title #\n\n   ###### Six\n\n#\tTab",
            "> # Quoted title",
            "- # A",
            "1. ## B",
            "> - # C",
            "- > # D",
            "- - # E",
            "* # F\n+ # G\n123456789) # H",
            "   -    # I\n-\t# J\n- >\t# K",
            "---\n>\n-\n***\n| |\n",
            "```\n```",
            "```kotlin\n```",
            "~~~ text\n\n---\n~~~",
            "> ```kotlin\n> ---\n> ```",
            "```kotlin <!-- info -->\n```",
            "<!-- a -->",
            "<!-- a\n\nb\n-->",
            "<!-- never closed\n\ntext",
            "<!-- a --> <!-- b -->\n> <!-- c -->",
            "# Title <!-- a --> goes on",
            "<!-- a --> # Title",
            "<!-- a\n```\nb\n```\n-->",
            "<!--\n>\ntext",
        ).forEach { assertFalse(OkfCoverage.hasText(it), it) }
    }

    @Test
    fun `the documents of a file, the ones that count first, each group by path`() {
        val docs = listOf(
            RefDoc("z.md", document()),
            RefDoc("c.md", document(type = "Plan")),
            RefDoc("other.md", document(globs = "[\"lib/**\"]")),
            RefDoc("b.md", document()),
            RefDoc("a.md", document(extra = "status: draft\n")),
            RefDoc("invalid.md", "---\ntype: [\n$GLOBS---\ntext\n"),
        )
        val coverage = OkfCoverage(emptyList(), emptyList(), "docs", docs)
        assertEquals(
            listOf("docs/b.md" to null, "docs/z.md" to null, "docs/a.md" to "status is draft", "docs/c.md" to "type is Plan"),
            coverage.documentsFor(FILE).map { it.doc to it.reason },
        )
        assertEquals(emptyList<OkfCoverage.MatchingDocument>(), coverage.documentsFor("src/test/B.kt"))
    }

    @Test
    fun `long bodies without text are read in linear time and without recursion`() {
        val n = 200_000
        val bodies = mapOf(
            "quote levels on one line" to ">".repeat(1 shl 20),
            "quote levels in a fence" to "> ".repeat(n) + "```\n" + "> ".repeat(n) + "\n" + "> ".repeat(n) + "```",
            "comments on one line" to "<!-- a -->".repeat(n),
            "comment openers" to "<!--".repeat(n),
            "a long comment" to "<!-- $MIB -->",
            "comment lines" to "<!--\na\n-->\n".repeat(n),
            "backticks" to "`".repeat(1 shl 20) + "\n---",
            "hashes" to "#".repeat(1 shl 20),
            "blanks" to " ".repeat(1 shl 20),
            "headings" to "# a\n".repeat(n),
            "a long heading" to "# $MIB",
            "list markers before a heading" to "- 1. ".repeat(n) + "# a",
            "empty lines" to "\n".repeat(1 shl 20),
        )
        assertAll(
            bodies.map { (name, body) ->
                { assertFalse(withinSeconds(20) { onStack(256) { OkfCoverage.hasText(body) } }, name) }
            },
        )
    }

    private fun assertReason(reason: String?, text: String, path: String = "guide.md") {
        val coverage = coverage(text, path = path)
        assertEquals(reason, coverage.nearMisses(FILE).singleOrNull()?.reason, "$path\n$text")
        assertEquals(reason == null, coverage.isCovered(FILE), "$path\n$text")
    }

    private fun coverage(
        text: String? = null,
        path: String = "guide.md",
        requiredFor: List<String> = listOf("src/**"),
        requiredExcept: List<String> = emptyList(),
        version: OkfVersion = OkfVersion.V0_3,
    ) = OkfCoverage(requiredFor, requiredExcept, "docs", listOfNotNull(text?.let { RefDoc(path, it) }), version)

    private fun document(
        type: String? = "Guide",
        title: String? = "T",
        description: String? = "D",
        globs: String? = "[\"src/main/**\"]",
        extra: String = "",
        body: String = "# T\n\ntext\n",
    ): String {
        val keys = listOf("type" to type, "title" to title, "description" to description, "code_paths" to globs)
        return "---\n" + keys.filter { it.second != null }.joinToString("") { (key, value) -> "$key: $value\n" } + "$extra---\n$body"
    }

    private companion object {
        const val FILE = "src/main/a/A.kt"
        const val GLOBS = "code_paths: [\"src/main/**\"]\n"
    }
}
