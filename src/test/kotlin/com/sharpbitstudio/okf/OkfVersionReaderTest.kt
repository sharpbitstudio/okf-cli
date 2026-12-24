package com.sharpbitstudio.okf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import org.junit.jupiter.api.io.TempDir
import java.io.File

class OkfVersionReaderTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `plain scalars by version`() = assertScalars(
        Row("", "null", "null"),
        Row("~", "null", "null"),
        Row("null", "null", "null"),
        Row("Null", "null", "null"),
        Row("NULL", "null", "null"),
        Row("nULL", "text nULL", "text nULL"),
        Row("true", "bool true", "bool true"),
        Row("True", "bool true", "bool true"),
        Row("TRUE", "bool true", "bool true"),
        Row("false", "bool false", "bool false"),
        Row("False", "bool false", "bool false"),
        Row("FALSE", "bool false", "bool false"),
        Row("tRUE", "text tRUE", "text tRUE"),
        Row("yes", "bool true", "text yes"),
        Row("No", "bool false", "text No"),
        Row("ON", "bool true", "text ON"),
        Row("off", "bool false", "text off"),
        Row("y", "text y", "text y"),
        Row("0", "number 0", "number 0"),
        Row("42", "number 42", "number 42"),
        Row("-7", "number -7", "number -7"),
        Row("+5", "number 5", "number +5"),
        Row("010", "number 8", "number 010"),
        Row("08", "text 08", "number 08"),
        Row("0o17", "text 0o17", "number 0o17"),
        Row("0o18", "text 0o18", "text 0o18"),
        Row("-0o17", "text -0o17", "text -0o17"),
        Row("0x1F", "number 31", "number 0x1F"),
        Row("-0x1F", "number -31", "text -0x1F"),
        Row("0x1G", "text 0x1G", "text 0x1G"),
        Row("0b101", "number 5", "text 0b101"),
        Row("1_000", "number 1000", "text 1_000"),
        Row("1:30", "number 90", "text 1:30"),
        Row("12:30:45", "number 45045", "text 12:30:45"),
        Row("1:30.5", "number 90.5", "text 1:30.5"),
        Row("1.10", "number 1.1", "number 1.10"),
        Row("1.", "number 1.0", "number 1."),
        Row(".5", "number 0.5", "number .5"),
        Row("-.5", "number -0.5", "number -.5"),
        Row("1e3", "number 1000.0", "number 1e3"),
        Row("1.5E-3", "number 0.0015", "number 1.5E-3"),
        Row("1_0.5", "number 10.5", "text 1_0.5"),
        Row("1e", "text 1e", "text 1e"),
        Row(".", "text .", "text ."),
        Row("1.2.3", "text 1.2.3", "text 1.2.3"),
        Row(".inf", "number Infinity", "number .inf"),
        Row("-.INF", "number -Infinity", "number -.INF"),
        Row("+.Inf", "number Infinity", "number +.Inf"),
        Row(".iNF", "text .iNF", "text .iNF"),
        Row(".nan", "number NaN", "number .nan"),
        Row(".NaN", "number NaN", "number .NaN"),
        Row("-.nan", "text -.nan", "text -.nan"),
        Row("=", "text =", "text ="),
        Row("<<", "invalid", "text <<"),
        Row("2026-12-23", "text 2026-12-23", "text 2026-12-23"),
        Row("2026-12-23T10:00:00Z", "text 2026-12-23T10:00:00Z", "text 2026-12-23T10:00:00Z"),
        Row("\"010\"", "text 010", "text 010"),
        Row("'yes'", "text yes", "text yes"),
        Row("\"\"", "text ", "text "),
    )

    @Test
    fun `explicit tags by version`() = assertScalars(
        Row("!!int 010", "number 8", "number 010"),
        Row("!!int \"42\"", "number 42", "number 42"),
        Row("!!int 0b101", "number 5", "invalid"),
        Row("!!int 1_000", "number 1000", "invalid"),
        Row("!!int 1.5", "invalid", "invalid"),
        Row("!!int \"\"", "invalid", "invalid"),
        Row("!!float 3", "number 3.0", "number 3"),
        Row("!!float .inf", "number Infinity", "number .inf"),
        Row("!!float 1_0.5", "number 10.5", "invalid"),
        Row("!!float nope", "invalid", "invalid"),
        Row("!!bool TRUE", "bool true", "bool true"),
        Row("!!bool yes", "bool true", "invalid"),
        Row("!!bool nope", "null", "invalid"),
        Row("!!null", "null", "null"),
        Row("!!null \"\"", "null", "null"),
        Row("!!null x", "null", "invalid"),
        Row("!!str 010", "text 010", "text 010"),
        Row("!!str yes", "text yes", "text yes"),
    )

    @Test
    fun `a value that does not match its explicit tag is named in the problem`() {
        fun reason(value: String) = invalid("v: $value", OkfVersion.V0_3)
        val prefix = "frontmatter YAML does not parse: value does not match its explicit tag"
        assertEquals("$prefix (For input string: \"0b101\")", reason("!!int 0b101"))
        assertEquals("$prefix (For input string: \"yes\")", reason("!!bool yes"))
        assertEquals("$prefix (For input string: \"x\")", reason("!!null x"))
        assertEquals("$prefix (not a scalar)", reason("!!int [1]"))
        assertEquals("$prefix (For input string: \"x\")", invalid("!!null x", OkfVersion.V0_3))
    }

    @Test
    fun `other explicit tags are read alike by both versions`() {
        for (value in listOf("!!timestamp 2026-12-23", "!!set {a, b}", "!!seq [a]", "!!map {a: b}", "!custom x")) {
            assertEquals(parse("v: $value", OkfVersion.V0_2), parse("v: $value", OkfVersion.V0_3), value)
        }
    }

    @Test
    fun `merge key is an ordinary key only in 0_3`() {
        val yaml = "base: &base {a: 1}\n<<: *base"
        assertEquals(setOf("base", "a"), data(yaml, OkfVersion.V0_2).keys)
        assertEquals(setOf("base", "<<"), data(yaml, OkfVersion.V0_3).keys)
    }

    @Test
    fun `duplicate keys by version`() {
        for (version in OkfVersion.entries) {
            assertTrue("found duplicate key a" in invalid("a: 1\na: 2", version))
            assertTrue("found duplicate key" in invalid("010: a\n010: b", version))
        }
        assertTrue("found duplicate key true" in invalid("yes: a\non: b", OkfVersion.V0_2))
        assertEquals(setOf("yes", "on"), data("yes: a\non: b", OkfVersion.V0_3).keys)
        assertTrue("found duplicate key 1" in invalid("1: a\n0x1: b", OkfVersion.V0_2))
        assertEquals(setOf("1", "0x1"), data("1: a\n0x1: b", OkfVersion.V0_3).keys)
    }

    @Test
    fun `numbers of any length stay numbers in 0_3`() {
        val digits = "9".repeat(1 shl 20)
        withinSeconds(20) {
            for (number in listOf(digits, "0x$digits", "$digits.$digits", "1e$digits")) {
                val value = data("v: $number", OkfVersion.V0_3)["v"]
                assertTrue(value is YamlNumber, "not a number: ${number.take(3)}…")
                assertSameText(number, value.toString())
            }
            for (text in listOf("${digits}x", "$digits.${digits}x", "1e${digits}x")) {
                assertSameText(text, data("v: $text", OkfVersion.V0_3)["v"])
            }
        }
        assertSameText(digits, data("v: $digits", OkfVersion.V0_2)["v"])
    }

    @Test
    fun `document that is not a mapping`() {
        assertEquals("frontmatter must be a YAML mapping, got Number", invalid("42", OkfVersion.V0_3))
        for (version in OkfVersion.entries) {
            assertEquals("frontmatter must be a YAML mapping, got String", invalid("text", version))
            assertEquals("frontmatter must be a YAML mapping, got Boolean", invalid("true", version))
            assertEquals("frontmatter must be a YAML mapping, got ArrayList", invalid("- a", version))
            assertEquals(emptyMap<String, Any?>(), data("", version))
            assertEquals(emptyMap<String, Any?>(), data("~", version))
        }
    }

    @Test
    fun `empty values of four keys count as absent only in 0_3`() {
        for (key in listOf("status", "stale_after", "superseded_by", "tags")) {
            for (value in listOf("", "~", "\"\"", "\"  \"", "[]")) {
                assertEquals(setOf(key, "type"), data("$key: $value\ntype: Guide", OkfVersion.V0_2).keys, "$key: $value")
                assertEquals(setOf("type"), data("$key: $value\ntype: Guide", OkfVersion.V0_3).keys, "$key: $value")
            }
            for (value in listOf("x", "[\"\"]", "{}", "0", "false")) {
                assertEquals(setOf(key), data("$key: $value", OkfVersion.V0_3).keys, "$key: $value")
            }
        }
        assertEquals(setOf("title", "code_paths"), data("title:\ncode_paths: []", OkfVersion.V0_3).keys)
    }

    @Test
    fun `scalar tags are split at commas only in 0_2`() {
        fun tags(value: String, version: OkfVersion) = Frontmatter.Present(data("tags: $value", version)).tags(version)
        assertEquals(listOf("a", "b"), tags("a, b", OkfVersion.V0_2))
        assertEquals(listOf("a, b"), tags("a, b", OkfVersion.V0_3))
        assertEquals(listOf("a", "7"), tags("[a, 007]", OkfVersion.V0_2))
        assertEquals(listOf("a", "007"), tags("[a, 007]", OkfVersion.V0_3))
        assertEquals(emptyList<String>(), tags("[]", OkfVersion.V0_3))
    }

    @Test
    fun `check reads documents and renders indexes by the version`() {
        write("index.md", "okf_version: \"0.3\"")
        write("guide.md", "type: Guide\nstatus: []")
        write("features/a.md", "type: Feature Record\ntitle: 1.10\ntags: x,y")
        val features = dir.resolve(OkfIndexRenderer.FEATURES_DIR)
        val config = TestConfigs.SR
        features.resolve("index.md").writeText(
            OkfIndexRenderer.renderFeaturesIndex(features, config.indexCommand, config.indexLanguage, OkfVersion.V0_3),
        )
        assertEquals(emptyList<String>(), OkfChecker.check(dir, config, strict = true).problems)
        assertEquals(
            listOf(
                "guide.md: status '[]' must be one of [draft, stable, deprecated]",
                "index.md: okf_version must be the string \"0.2\" or \"0.3\" (quoted), got '0.3'",
                "features/index.md: out of date or edited by hand — run ${config.indexCommand}",
            ),
            OkfChecker.check(dir, config, strict = true, version = OkfVersion.V0_2).problems,
        )
    }

    @Test
    fun `ADR and feature entries by version`() {
        write("adr/ADR-001-a.md", "type: ADR\ntitle: 1.10\nadr_status: Accepted\ntags: x,y")
        write("features/a.md", "type: Feature Record\ntitle: 1.10\ntags: x,y")
        fun entries(version: OkfVersion): List<String> {
            val adr = OkfIndexRenderer.renderAdrIndex(dir.resolve("adr"), "okf index", IndexLanguage.EN, AdrReadmeLink.AUTO, version)
            val features = OkfIndexRenderer.renderFeaturesIndex(dir.resolve("features"), "okf index", IndexLanguage.EN, version)
            return (adr + features).lines().filter { it.startsWith("* ") }
        }
        assertEquals(
            listOf("* [ADR-001 — 1.1](./ADR-001-a.md) - `tags: x, y`", "* [1.1](./a.md) - `tags: x, y`"),
            entries(OkfVersion.V0_2),
        )
        assertEquals(
            listOf("* [ADR-001 — 1.10](./ADR-001-a.md) - `tags: x,y`", "* [1.10](./a.md) - `tags: x,y`"),
            entries(OkfVersion.V0_3),
        )
    }

    @Test
    fun `impact reads code_paths by the version`() {
        val docs = listOf(RefDoc("guide.md", "---\ntype: Guide\ncode_paths: [on]\n---\n"))
        fun documents(version: OkfVersion) =
            OkfImpact.evaluate(docs, "docs", listOf("on"), emptyList(), emptySet(), { emptyList() }, { a, b -> a == b }, version).documents
        assertEquals(0, documents(OkfVersion.V0_2))
        assertEquals(1, documents(OkfVersion.V0_3))
    }

    @Test
    fun `federated repository reads its documents by its version`() {
        write("docs/guide.md", "type: Guide\ntitle: yes")
        fun title(version: OkfVersion) = FederatedRepo(dir, TestConfigs.SR, version).docs.single().second.data["title"]
        assertEquals(true, title(OkfVersion.V0_2))
        assertEquals("yes", title(OkfVersion.V0_3))
    }

    private class Row(val written: String, val v02: String, val v03: String)

    private fun assertScalars(vararg rows: Row) = assertAll(
        rows.flatMap { row ->
            listOf(OkfVersion.V0_2 to row.v02, OkfVersion.V0_3 to row.v03).map { (version, expected) ->
                { assertEquals(expected, scalar(row.written, version), "<${row.written}> in ${version.value}") }
            }
        },
    )

    private fun scalar(written: String, version: OkfVersion): String =
        when (val fm = parse("v: $written", version)) {
            is Frontmatter.Present -> when (val value = fm.data["v"]) {
                null -> "null"
                is Boolean -> "bool $value"
                is Number, is YamlNumber -> "number $value"
                is String -> "text $value"
                else -> "${value::class.simpleName} $value"
            }
            is Frontmatter.Invalid -> "invalid"
            Frontmatter.Absent -> "absent"
        }

    private fun parse(yaml: String, version: OkfVersion) = OkfFrontmatter.parse("---\n$yaml\n---\n", version)

    private fun data(yaml: String, version: OkfVersion): Map<String, Any?> =
        when (val fm = parse(yaml, version)) {
            is Frontmatter.Present -> fm.data
            else -> error("not valid: ${fm.toString().take(200)}")
        }

    private fun invalid(yaml: String, version: OkfVersion): String = (parse(yaml, version) as Frontmatter.Invalid).reason

    private fun write(path: String, frontmatter: String) {
        dir.resolve(path).apply { parentFile.mkdirs() }.writeText("---\n$frontmatter\n---\n# Doc\n")
    }
}
