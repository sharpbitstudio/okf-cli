package com.sharpbitstudio.okf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant

class OkfVersionRulesTest {
    @TempDir
    lateinit var dir: File
    private var bundles = 0

    @Test
    fun `root index may hold other keys only in 0_3`() {
        fun problems(version: OkfVersion) =
            check(version, "index.md" to "---\nokf_version: \"${version.value}\"\ntitle: Docs\ndescription: All\n---\n# Docs\n").problems
        assertEquals(
            listOf("index.md: bundle-root index.md frontmatter may only hold okf_version, found also: [description, title]"),
            problems(OkfVersion.V0_2),
        )
        assertEquals(emptyList<String>(), problems(OkfVersion.V0_3))
    }

    @Test
    fun `timestamps by version`() {
        val rows = listOf(
            Triple("2026-09-25T00:00:00Z", true, true),
            Triple("2026-09-25t00:00:00z", true, true),
            Triple("2026-09-25T00:00:00.123456789+02:00", true, true),
            Triple("2026-09-25T00:00:00.1234567890Z", false, false),
            Triple("2026-09-25T00:00Z", true, false),
            Triple("2026-09-25T00:00:00", false, false),
            Triple("2026-09-25 00:00:00Z", false, false),
            Triple("2026-09-25", false, true),
            Triple("2026-02-30", false, false),
            Triple("2026-02-30T00:00:00Z", false, false),
            Triple("2026-09-25T00:00:00+18:00", true, true),
            Triple("2026-09-25T00:00:00-00:00", true, true),
            Triple("2026-09-25T00:00:00+19:00", false, false),
            Triple("2026-06-30T23:59:60Z", false, false),
            Triple("-0001-01-01T00:00:00Z", true, false),
            Triple("soon", false, false),
        )
        assertAll(
            rows.flatMap { (value, valid02, valid03) ->
                listOf(
                    { assertEquals(if (valid02) emptyList<String>() else timestampProblems02(value), stamped(value, OkfVersion.V0_2), "0.2 $value") },
                    { assertEquals(if (valid03) emptyList<String>() else timestampProblems03(value), stamped(value, OkfVersion.V0_3), "0.3 $value") },
                )
            },
        )
        for (value in listOf("2026-09-25T00:00:00+0200", "2026-09-25T00:00:00+02", "2026-09-25T00:00:00.Z", "20260925", "2026-9-25")) {
            assertEquals(timestampProblems03(value), stamped(value, OkfVersion.V0_3))
        }
    }

    @Test
    fun `stale_after equal to now is reached only in 0_3`() {
        fun warnings(value: String, version: OkfVersion) =
            check(version, "guide.md" to "---\ntype: Guide\nstale_after: $value\n---\n").warnings
        fun past(value: String) = listOf("guide.md: stale_after $value is in the past — review and re-verify the content.")
        fun reached(value: String) = listOf("guide.md: stale_after $value has been reached — review and re-verify the content.")
        for (value in listOf("2026-09-25T00:00:00Z", "2026-09-25T02:00:00+02:00")) {
            assertEquals(emptyList<String>(), warnings(value, OkfVersion.V0_2))
            assertEquals(reached(value), warnings(value, OkfVersion.V0_3))
        }
        val before = "2026-09-24T23:59:59Z"
        assertEquals(past(before), warnings(before, OkfVersion.V0_2))
        assertEquals(reached(before), warnings(before, OkfVersion.V0_3))
        assertEquals(reached("2026-09-25"), warnings("2026-09-25", OkfVersion.V0_3))
        assertEquals(emptyList<String>(), warnings("2026-09-26", OkfVersion.V0_3))
        for (version in OkfVersion.entries) assertEquals(emptyList<String>(), warnings("2026-09-25T00:00:00.000000001Z", version))
    }

    @Test
    fun `ADR tags by version`() {
        fun problems(tags: String, version: OkfVersion) = check(version, ADR to adr("tags" to tags)).problems
        fun list(got: String) =
            listOf("$ADR: ADR requires `tags` as a non-empty YAML list of strings (e.g. tags: [grpc, security]), got '$got'")
        fun scalarOrList(got: String) = listOf(
            "$ADR: ADR requires `tags` as a non-empty string without a comma or a non-empty YAML list of strings " +
                "(e.g. tags: [grpc, security]), got '$got'",
        )
        assertEquals(list("grpc"), problems("grpc", OkfVersion.V0_2))
        assertEquals(emptyList<String>(), problems("grpc", OkfVersion.V0_3))
        assertEquals(list("true"), problems("yes", OkfVersion.V0_2))
        assertEquals(emptyList<String>(), problems("yes", OkfVersion.V0_3))
        for (value in listOf("a, b", "2024", "{a=b}")) {
            val yaml = value.replace("=", ": ")
            assertEquals(list(value), problems(yaml, OkfVersion.V0_2))
            assertEquals(scalarOrList(value), problems(yaml, OkfVersion.V0_3))
        }
        assertEquals(list("[]"), problems("[]", OkfVersion.V0_2))
        assertEquals(scalarOrList("null"), problems("[]", OkfVersion.V0_3))
        for (version in OkfVersion.entries) {
            assertEquals(emptyList<String>(), problems("[a, b]", version))
            assertEquals(listOf("$ADR: tags[0] must be a non-empty string, got '2024'"), problems("[2024]", version))
        }
    }

    @Test
    fun `superseded_by of an ADR by version`() {
        fun relative(value: String) = "superseded_by '$value' must be a relative path (e.g. ./ADR-NNN-....md)"
        fun notAdr(value: String) = "superseded_by '$value' must point to an ADR file in adr/ (ADR-NNN-<slug>.md)"
        fun missing(value: String) = "superseded_by target '$value' does not exist"
        val itself = "superseded_by must not point to the ADR itself"
        fun assertRow(value: String, v02: String?, v03: String?, yaml: String = "\"$value\"") {
            assertEquals(listOfNotNull(v02), supersededAdr(yaml, OkfVersion.V0_2), "0.2 $value")
            assertEquals(listOfNotNull(v03), supersededAdr(yaml, OkfVersion.V0_3), "0.3 $value")
        }
        for (value in listOf("./ADR-002-b.md", "ADR-002-b.md", "../adr/ADR-002-b.md", " ./ADR-002-b.md ", "./ADR-003-c d.md", "./ADR-004-bare.md")) {
            assertRow(value, null, null)
        }
        assertRow("/adr/ADR-002-b.md", relative("/adr/ADR-002-b.md"), null)
        assertRow("./ADR-003-c%20d.md", missing("./ADR-003-c%20d.md"), null)
        assertRow("./ADR-001-example.md", itself, itself)
        assertRow("/adr/ADR-001-example.md", relative("/adr/ADR-001-example.md"), itself)
        assertRow("./ADR-009-gone.md", missing("./ADR-009-gone.md"), missing("./ADR-009-gone.md"))
        assertRow("/adr/ADR-009-gone.md", relative("/adr/ADR-009-gone.md"), missing("/adr/ADR-009-gone.md"))
        for (value in listOf("../guide.md", "./notes.md", "https://example.com/adr/ADR-002-b.md")) assertRow(value, notAdr(value), notAdr(value))
        assertRow("12", notAdr("12"), notAdr("12"), yaml = "12")
        assertRow("[a]", notAdr("[a]"), notAdr("[a]"), yaml = "[a]")
        val required = "adr_status Superseded requires superseded_by"
        assertRow("empty", required, required, yaml = "")

        assertEquals(listOf(missing("./ADR-002-B.md")), supersededAdr("./ADR-002-B.md", OkfVersion.V0_3))
        val notPaths = listOf(
            "./ADR-002-b.md#x", "./ADR-002-b.md?x", "./ADR-002-b%ZZ.md", "//adr/ADR-002-b.md", "%2F%2Fadr/ADR-002-b.md", "/%2Fadr/ADR-002-b.md",
            "C:/adr/ADR-002-b.md", "/C:/../adr/ADR-002-b.md", "..%5Cadr/ADR-002-b.md", "./ADR-002-b%00.md", "/../adr/ADR-002-b.md", "../../adr/ADR-002-b.md",
            "https:/../ADR-002-b.md", "./ADR-002-b.md/", ".//ADR-002-b.md", "/adr%2FADR-002-b.md",
            "/adr/ADR-002-b.md/.", "./ADR-002-b.md/%2E", "./ADR-002-b.md/x/..",
        )
        for (value in notPaths) assertEquals(listOf(notAdr(value)), supersededAdr("\"$value\"", OkfVersion.V0_3), value)
    }

    @Test
    fun `superseded_by on an ADR that is not Superseded is rejected by both versions, except an empty one in 0_3`() {
        val problem = "$ADR: superseded_by is only allowed with adr_status Superseded (got adr_status 'Accepted')"
        for (version in OkfVersion.entries) {
            assertEquals(listOf(problem), check(version, ADR to adr("superseded_by" to "./ADR-002-b.md")).problems)
        }
        assertEquals(listOf(problem), check(OkfVersion.V0_2, ADR to adr("superseded_by" to "")).problems)
        assertEquals(emptyList<String>(), check(OkfVersion.V0_3, ADR to adr("superseded_by" to "")).problems)
    }

    @Test
    fun `superseded_by of other documents is checked only in 0_3`() {
        val valid = listOf(
            "b.md", "./b.md", " b.md ", "../guide.md", "/guide.md", "/plans/./b.md", "../two%20words.md", "../two words.md", "../c%23.md",
            "https://example.com/new", "HTTP://example.com", "https://user@example.com:8443/a?b=c#d",
        )
        val notPaths = listOf(
            "https:///new", "http:new", "https://exa mple.com/", "https://", "#new", "../guide.md#new", "../guide.md?new", "../c#.md",
            "../guide%ZZ.md", "../guide.md%", "..%5Cguide.md", "//guide.md", "%2F%2Fguide.md", "../guide%00.md", "../guide%0A.md",
            "C:/guide.md", "/C:/../guide.md", "c%3A/guide.md", "../../guide.md", "/../guide.md", "/", "../guide.md/", "..//guide.md", "../guide.md%2F",
            "ftp://example.com/new", "..%2fguide.md", "../guide.md/.", "/guide.md/%2e", "../guide.md/x/..", ".", "..",
        )
        val itself = listOf("a.md", "/plans/a.md", "../plans/a.md")
        val notDocuments = listOf(
            "../Guide.md", "../missing.md", "../untyped.md", "../number.md", "../blank.md", "../bare.md", "index.md", "../log.md",
        )
        val expected = valid.map { it to null as String? } +
            notPaths.map {
                it to "superseded_by '$it' must be a path in the bundle (relative, or from the bundle root with a leading /) or an http(s) URL"
            } +
            itself.map { it to "superseded_by must not point to the document itself" } +
            notDocuments.map { it to "superseded_by '$it' does not name a document of the bundle" }
        assertAll(
            expected.flatMap { (value, problem) ->
                listOf(
                    { assertEquals(emptyList<String>(), superseded("\"$value\"", "deprecated", OkfVersion.V0_2), "0.2 $value") },
                    { assertEquals(listOfNotNull(problem), superseded("\"$value\"", "deprecated", OkfVersion.V0_3), "0.3 $value") },
                )
            },
        )
    }

    @Test
    fun `superseded_by of other documents needs status deprecated and a string in 0_3`() {
        fun assertRow(yaml: String, status: String, expected: String?) {
            assertEquals(emptyList<String>(), superseded(yaml, status, OkfVersion.V0_2), "0.2 $yaml $status")
            assertEquals(listOfNotNull(expected), superseded(yaml, status, OkfVersion.V0_3), "0.3 $yaml $status")
        }
        assertRow("b.md", "stable", "superseded_by is only allowed with status deprecated (got status 'stable')")
        assertRow("b.md", "", "superseded_by is only allowed with status deprecated (got status '<missing>')")
        assertRow("[../gone.md]", "draft", "superseded_by is only allowed with status deprecated (got status 'draft')")
        assertRow("12", "deprecated", "superseded_by must be a string, got '12'")
        assertRow("true", "deprecated", "superseded_by must be a string, got 'true'")
        assertRow("[b.md]", "deprecated", "superseded_by must be a string, got '[b.md]'")
        for (empty in listOf("", "\" \"", "[]")) assertRow(empty, "stable", null)
    }

    @Test
    fun `log must not have frontmatter in 0_3`() {
        for (path in listOf("log.md", "plans/log.md")) {
            for (text in listOf("---\ntitle: Log\n---\n## later\n", "---\ntitle: [\n---\n## later\n", "---\n## later\n", "\n---\n## later\n")) {
                assertEquals(emptyList<String>(), check(OkfVersion.V0_2, path to text).problems)
                assertEquals(
                    listOf("$path: log.md is reserved and must not have frontmatter"),
                    check(OkfVersion.V0_3, path to text).problems,
                )
            }
        }
    }

    @Test
    fun `log headings are dates, newest first, in 0_3`() {
        val headings = listOf("2026-03-02", "2026-03-02", "2026-03-01", "2026-03-05", "soon", "2026-02-30", "2026-03-06", "2026-03-04", "")
        val text = "# Log\n\n" + headings.joinToString("\n") { "## $it" } + "\n### Free\n* entry\n"
        for (path in listOf("log.md", "plans/log.md")) {
            for (written in listOf(text, "\uFEFF" + text.replace("\n", "\r\n"))) {
                assertEquals(emptyList<String>(), check(OkfVersion.V0_2, path to written).problems)
                assertEquals(
                    listOf(
                        "$path:6: date 2026-03-05 is later than 2026-03-01 above it — newest first",
                        "$path:7: heading 'soon' must be a date (## YYYY-MM-DD)",
                        "$path:8: heading '2026-02-30' must be a date (## YYYY-MM-DD)",
                        "$path:9: date 2026-03-06 is later than 2026-03-05 above it — newest first",
                        "$path:11: heading '' must be a date (## YYYY-MM-DD)",
                    ),
                    check(OkfVersion.V0_3, path to written).problems,
                )
            }
        }
    }

    @Test
    fun `log headings in a comment are not dates to check`() {
        val text = "# Log\n\n<!-- Template:\n## YYYY-MM-DD\n* entry\n-->\n## 2026-03-02\n* entry\n"
        for (version in OkfVersion.entries) assertEquals(emptyList<String>(), check(version, "log.md" to text).problems)
    }

    @Test
    fun `level 2 ATX headings`() {
        val rows = listOf(
            "## a" to "a", " ## a" to "a", "  ## a" to "a", "   ## a" to "a", "    ## a" to null, "\t## a" to null, "##\ta" to "a",
            "##" to "", "## " to "", "##\t" to "", "##a" to null, "##\u00a0a" to null, "# a" to null, "### a" to null, "###" to null,
            "##  a \t " to "a", "## a b" to "a b", "## a ##" to "a", "## a # \t" to "a", "## a\t###" to "a", "## a#" to "a#", "## a ## b" to "a ## b",
            "## ##" to "", "## #" to "", "> ## a" to null, "- ## a" to null,
        )
        for ((line, text) in rows) {
            assertEquals(listOfNotNull(text).map { MdHeading(1, it) }, OkfMarkdown.level2Headings(line), "<$line>")
        }
        val blocks = "# Log\n\n```\n## fenced\n```\n> ## quoted\n> ~~~\n> ## both\n\n- item\n  ## in a list\n"
        assertEquals(listOf(MdHeading(11, "in a list")), OkfMarkdown.level2Headings(blocks))
        val comments = listOf(
            "<!-- Template\n## a\n\n## b\n-->\n## c" to listOf(6),
            "<!-- Links -->\n## a" to listOf(2),
            "   <!--\n## a\n--> text\n## b" to listOf(4),
            "    <!--\n## a" to listOf(2),
            "text <!--\n## a\n-->\n## b" to listOf(2, 4),
            "## a\n<!-- unclosed\n\n## b" to listOf(1),
            "> <!-- unclosed\n## a" to listOf(2),
            "<!--\n> -->\n## a" to listOf(3),
        )
        for ((markdown, headings) in comments) {
            assertEquals(headings, OkfMarkdown.level2Headings(markdown).map { it.line }, "<$markdown>")
        }
    }

    @Test
    fun `values in 0_3 problems are one printable line`() {
        val invalid = "---\ntype: Guide\nstale_after: \"x\\ay\"\ngenerated:\n  by: me\n  at: \"x\\ay\"\n---\n"
        assertEquals(
            listOf("guide.md: ${stampProblem03("generated", "x\\u0007y")}", "guide.md: ${staleProblem03("x\\u0007y")}"),
            check(OkfVersion.V0_3, "guide.md" to invalid).problems,
        )
        assertEquals(
            listOf("guide.md: ${stampProblem02("generated", "x\u0007y")}", "guide.md: ${staleProblem02("x\u0007y")}"),
            check(OkfVersion.V0_2, "guide.md" to invalid).problems,
        )
        assertEquals(
            listOf("superseded_by 'x\\u2028y.md' does not name a document of the bundle"),
            superseded("\"x\\Ly.md\"", "deprecated", OkfVersion.V0_3),
        )
        assertEquals(
            listOf("log.md:1: heading 'x\\u0007y' must be a date (## YYYY-MM-DD)"),
            check(OkfVersion.V0_3, "log.md" to "## x\u0007y\n").problems,
        )
    }

    @Test
    fun `long values and headings are checked in linear time`() {
        val many = 1 shl 18
        withinSeconds(20) {
            val fraction = "2026-09-25T00:00:00.${"1".repeat(many)}Z"
            assertSameText(timestampProblems03(fraction), stamped(fraction, OkfVersion.V0_3))
            assertSameText("a/".repeat(many) + "b.md", OkfBundle.resolve("/" + "a/".repeat(many) + "b.md", "x.md"))
            assertSameText("A".repeat(many), OkfBundle.resolve("%41".repeat(many), "x.md"))
            assertNull(OkfBundle.resolve("../".repeat(many), "x.md"))
            assertNull(OkfBundle.resolve("/".repeat(many), "x.md"))
            assertEquals(emptyList<String>(), superseded("\"https://example.com/$MIB\"", "deprecated", OkfVersion.V0_3))
            assertEquals(listOf(MdHeading(1, "a")), OkfMarkdown.level2Headings("##${" ".repeat(many)}a${" ".repeat(many)}${"#".repeat(many)}"))
            assertSameText(listOf(MdHeading(1, "a${"#".repeat(many)}")), OkfMarkdown.level2Headings("## a${"#".repeat(many)}"))
            assertEquals(emptyList<MdHeading>(), OkfMarkdown.level2Headings("#".repeat(many)))
        }
    }

    private fun stampProblem02(key: String, value: String) =
        "$key.at '$value' must be an ISO-8601 datetime with offset or Z (e.g. 2026-09-25T00:00:00Z); a date alone is not accepted"

    private fun stampProblem03(key: String, value: String) =
        "$key.at '$value' must be an RFC 3339 date-time with an offset or Z, or a date (e.g. 2026-09-25T00:00:00Z or 2026-09-25)"

    private fun staleProblem02(value: String) = "stale_after '$value' is not a valid ISO-8601 instant (e.g. 2026-12-31T00:00:00Z)"

    private fun staleProblem03(value: String) =
        "stale_after '$value' is not a valid RFC 3339 date-time or date (e.g. 2026-12-31T00:00:00Z or 2026-12-31)"

    private fun timestampProblems02(value: String) =
        listOf(stampProblem02("generated", value), stampProblem02("verified[0]", value), staleProblem02(value)).map { "guide.md: $it" }

    private fun timestampProblems03(value: String) =
        listOf(stampProblem03("generated", value), stampProblem03("verified[0]", value), staleProblem03(value)).map { "guide.md: $it" }

    private fun stamped(value: String, version: OkfVersion): List<String> {
        val frontmatter = "type: Guide\nstale_after: $value\ngenerated:\n  by: me\n  at: $value\nverified:\n  - by: me\n    at: $value"
        return check(version, "guide.md" to "---\n$frontmatter\n---\n").problems
    }

    private fun supersededAdr(yaml: String, version: OkfVersion): List<String> = check(
        version,
        ADR to adr("status" to "deprecated", "adr_status" to "Superseded", "superseded_by" to yaml),
        "adr/ADR-002-b.md" to adr(),
        "adr/ADR-003-c d.md" to adr(),
        "adr/ADR-004-bare.md" to "# Not migrated\n",
        "adr/notes.md" to "---\ntype: Guide\n---\n",
        "guide.md" to "---\ntype: Guide\n---\n",
    ).problems.map { it.removePrefix("$ADR: ") }

    private fun superseded(yaml: String, status: String, version: OkfVersion): List<String> = check(
        version,
        "plans/a.md" to "---\ntype: Plan\nstatus: $status\nsuperseded_by: $yaml\n---\n",
        "plans/b.md" to "---\ntype: Plan\n---\n",
        "plans/index.md" to "---\ntype: Guide\n---\n",
        "guide.md" to "---\ntype: Guide\n---\n",
        "two words.md" to "---\ntype: Guide\n---\n",
        "c#.md" to "---\ntype: Guide\n---\n",
        "untyped.md" to "---\ntitle: Untyped\n---\n",
        "number.md" to "---\ntype: 5\n---\n",
        "blank.md" to "---\ntype: \" \"\n---\n",
        "bare.md" to "# Not migrated\n",
        "log.md" to "# Log\n",
    ).problems.filter { it.startsWith("plans/a.md: ") }.map { it.removePrefix("plans/a.md: ") }

    private fun adr(vararg changes: Pair<String, String>): String {
        val fields = linkedMapOf(
            "type" to "ADR",
            "title" to "Example",
            "description" to "When to read",
            "tags" to "[testing]",
            "status" to "stable",
            "adr_status" to "Accepted",
            "adr_date" to "2026-07-01",
        ) + changes
        return "---\n" + fields.entries.joinToString("") { "${it.key}: ${it.value}\n" } + "---\n# ADR\n"
    }

    private fun check(version: OkfVersion, vararg files: Pair<String, String>): OkfCheckResult {
        val root = dir.resolve("bundle-${bundles++}")
        val rootIndex = "index.md" to "---\nokf_version: \"${version.value}\"\n---\n# Docs\n"
        for ((path, text) in listOf(rootIndex) + files) root.resolve(path).apply { parentFile.mkdirs() }.writeText(text)
        val config = TestConfigs.SR
        val adrs = root.resolve(OkfIndexRenderer.ADR_DIR)
        if (adrs.isDirectory) {
            val index = OkfIndexRenderer.renderAdrIndex(adrs, config.indexCommand, config.indexLanguage, config.adrReadmeLink, version)
            adrs.resolve("index.md").writeText(index)
        }
        return OkfChecker.check(root, config, strict = false, now = NOW, version = version)
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-09-25T00:00:00Z")
        const val ADR = "adr/ADR-001-example.md"
    }
}
