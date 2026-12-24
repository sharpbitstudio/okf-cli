package com.sharpbitstudio.okf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant

class OkfVersionBundleTest {
    @TempDir
    lateinit var dir: File
    private val root get() = dir.resolve("docs")
    private val outside get() = dir.resolve("outside")

    @Test
    fun `entries whose name starts with a dot are outside a 0_3 bundle`() {
        write("guide.md", GUIDE)
        write(".hidden.md", BLOG)
        write(".drafts/a.md", BLOG)
        write("plans/.old/b.md", BLOG)
        write("features/.wip.md", FEATURE)
        val v02 = check(OkfVersion.V0_2)
        assertEquals(listOf(".drafts/a.md", ".hidden.md", "plans/.old/b.md").map { "$it: $NOT_A_TYPE" }, v02.problems)
        assertEquals(5, v02.validated)
        assertTrue("(./.wip.md)" in root.resolve("features/index.md").readText())

        val v03 = check(OkfVersion.V0_3)
        assertEquals(emptyList<String>(), v03.problems)
        assertEquals(1, v03.validated)
        assertFalse(".wip" in root.resolve("features/index.md").readText())
    }

    @Test
    fun `bundle root itself may start with a dot or be a symbolic link`() {
        val dotted = dir.resolve(".docs")
        dotted.resolve("guide.md").apply { parentFile.mkdirs() }.writeText(GUIDE)
        val linked = dir.resolve("linked").also { symbolicLink(it, dotted) }
        for (version in OkfVersion.entries) {
            for (root in listOf(dotted, linked)) assertEquals(listOf("guide.md"), OkfBundle.markdownFiles(root, version).map { it.path }, root.name)
        }
    }

    @Test
    fun `name that has no path is not an error`() {
        for (version in OkfVersion.entries) assertTrue(OkfBundle.includes(File("a\u0000.md"), version))
    }

    @Test
    fun `linked files and directories are outside a 0_3 bundle`() {
        outside.mkdirs()
        outside.resolve("x.md").writeText(BLOG)
        write("guide.md", GUIDE)
        write("b.md", GUIDE)
        symbolicLink(root.resolve("linked.md"), outside.resolve("x.md"))
        symbolicLink(root.resolve("linked"), outside)
        symbolicLink(root.resolve("inside.md"), root.resolve("b.md"))
        symbolicLink(root.resolve("gone.md"), outside.resolve("gone.md"))
        val v02 = check(OkfVersion.V0_2)
        assertEquals(listOf("linked.md", "linked/x.md").map { "$it: $NOT_A_TYPE" }, v02.problems)
        assertEquals(5, v02.validated)

        symbolicLink(root.resolve("plans/loop"), root)
        val v03 = withinSeconds(20) { check(OkfVersion.V0_3) }
        assertEquals(emptyList<String>(), v03.problems)
        assertEquals(2, v03.validated)
    }

    @Test
    fun `superseded_by does not name a linked document in 0_3`() {
        write("b.md", GUIDE)
        write("a.md", "---\ntype: Guide\nstatus: deprecated\nsuperseded_by: linked.md\n---\n")
        symbolicLink(root.resolve("linked.md"), root.resolve("b.md"))
        assertEquals(emptyList<String>(), check(OkfVersion.V0_2).problems)
        assertEquals(listOf("a.md: superseded_by 'linked.md' does not name a document of the bundle"), check(OkfVersion.V0_3).problems)
    }

    @Test
    fun `linked ADR directory has no index in 0_3`() {
        outside.resolve("adr").mkdirs()
        symbolicLink(root.resolve("adr"), outside.resolve("adr"))
        assertEquals(listOf("adr/index.md: missing — run ${TestConfigs.INDEX_COMMAND}"), check(OkfVersion.V0_2, writeIndexes = false).problems)
        assertEquals(emptyList<String>(), check(OkfVersion.V0_3, writeIndexes = false).problems)
    }

    @Test
    fun `linked README is not linked from the ADR index in 0_3`() {
        outside.mkdirs()
        val readme = outside.resolve("README.md").apply { writeText("# Read me\n") }
        symbolicLink(root.resolve("adr/README.md"), readme)
        fun index(version: OkfVersion, link: AdrReadmeLink) =
            OkfIndexRenderer.renderAdrIndex(root.resolve("adr"), "okf index", IndexLanguage.EN, link, version)
        assertTrue("(./README.md)" in index(OkfVersion.V0_2, AdrReadmeLink.AUTO))
        assertFalse("(./README.md)" in index(OkfVersion.V0_3, AdrReadmeLink.AUTO))
        assertTrue("(./README.md)" in index(OkfVersion.V0_3, AdrReadmeLink.ALWAYS))
    }

    @Test
    fun `linked generated indexes are problems in 0_3, and requireNoLinkedIndex names the first`() {
        outside.mkdirs()
        val other = outside.resolve("other.txt").apply { writeText("other") }
        write("adr/README.md", "# Read me\n")
        write("features/README.md", "# Read me\n")
        symbolicLink(root.resolve("adr/index.md"), other)
        symbolicLink(root.resolve("features/index.md"), outside.resolve("gone.md"))

        val v02 = check(OkfVersion.V0_2, writeIndexes = false).problems
        val command = TestConfigs.INDEX_COMMAND
        assertEquals(
            listOf("adr/index.md: out of date or edited by hand — run $command", "features/index.md: missing — run $command"),
            v02,
        )
        OkfBundle.requireNoLinkedIndex(root, OkfVersion.V0_2)

        val problems = listOf("adr/index.md", "features/index.md").map { "$it is a symbolic link — replace it with a regular file" }
        assertEquals(problems, check(OkfVersion.V0_3, writeIndexes = false).problems)
        val e = assertThrows<OkfException> { OkfBundle.requireNoLinkedIndex(root, OkfVersion.V0_3) }
        assertEquals(problems.first(), e.message)
    }

    @Test
    fun `linked root index is the only problem named for that file in 0_3`() {
        outside.mkdirs()
        symbolicLink(root.resolve("index.md"), outside.resolve("index.md"))
        val hub = TestConfigs.SR.copy(satellites = listOf(SATELLITE))
        fun problems(version: OkfVersion): List<String> {
            outside.resolve("index.md").writeText("---\nokf_version: \"${version.value}\"\n---\n# Docs\n")
            return OkfChecker.check(root, hub, strict = true, now = NOW, version = version).problems
        }
        assertEquals(
            listOf(
                "index.md: the Repos section needs one `${OkfIndexRenderer.REPOS_START}` line followed by one `${OkfIndexRenderer.REPOS_END}` line " +
                    "(found 0 start / 0 end marker line(s)) — add them, then run ${hub.indexCommand}",
            ),
            problems(OkfVersion.V0_2),
        )
        val problem = "index.md is a symbolic link — replace it with a regular file"
        assertEquals(listOf(problem), problems(OkfVersion.V0_3))
        assertEquals(problem, assertThrows<OkfException> { OkfBundle.requireNoLinkedIndex(root, OkfVersion.V0_3) }.message)
    }

    @Test
    fun `regular indexes do not stop okf index`() {
        write("adr/index.md", "# ADRs\n")
        check(OkfVersion.V0_3)
        for (version in OkfVersion.entries) OkfBundle.requireNoLinkedIndex(root, version)
    }

    @Test
    fun `federated repository finds a file by its exact name in 0_3`() {
        write("features/a.md", GUIDE)
        write("features/bare.md", "# Not migrated\n")
        fun file(path: String, version: OkfVersion) = FederatedRepo(dir, TestConfigs.SR, version).file(path)
        for (version in OkfVersion.entries) {
            for (path in listOf("features/a.md", "features/bare.md")) assertEquals(root.resolve(path), file(path, version))
            assertNull(file("features/gone.md", version))
        }
        assertNull(file("features/A.md", OkfVersion.V0_3))
        symbolicLink(root.resolve("features/linked.md"), root.resolve("features/a.md"))
        assertEquals(root.resolve("features/linked.md"), file("features/linked.md", OkfVersion.V0_2))
        assertNull(file("features/linked.md", OkfVersion.V0_3))
    }

    @Test
    fun `ADR index entry of a superseded ADR by version`() {
        fun successor(value: String, version: OkfVersion): String {
            write("adr/ADR-001-a.md", "---\ntype: ADR\ntitle: A\nadr_status: Superseded\nsuperseded_by: \"$value\"\n---\n")
            val index = OkfIndexRenderer.renderAdrIndex(root.resolve("adr"), "okf index", IndexLanguage.EN, AdrReadmeLink.AUTO, version)
            return index.lines().single { it.startsWith("* ") }.substringAfter(" → ")
        }
        fun assertRow(value: String, v02: String, v03: String) {
            assertEquals(v02, successor(value, OkfVersion.V0_2))
            assertEquals(v03, successor(value, OkfVersion.V0_3))
        }
        assertRow("./ADR-002-b.md", "[ADR-002](./ADR-002-b.md)", "[ADR-002](./ADR-002-b.md)")
        assertRow("/adr/ADR-002-b.md", "[ADR-002](/adr/ADR-002-b.md)", "[ADR-002](./ADR-002-b.md)")
        assertRow("/adr/ADR-002-b%20c.md", "[ADR-002](/adr/ADR-002-b%20c.md)", "[ADR-002](./ADR-002-b%20c.md)")
        assertRow("/adr/%41DR-002-b.md", "[/adr/%41DR-002-b.md](/adr/%41DR-002-b.md)", "[ADR-002](./%41DR-002-b.md)")
        assertRow("%41DR-002-b.md", "[%41DR-002-b.md](%41DR-002-b.md)", "[ADR-002](%41DR-002-b.md)")
        assertRow("./ADR-002-b%ZZ.md", "[ADR-002](./ADR-002-b%ZZ.md)", "[ADR-002](./ADR-002-b%ZZ.md)")
    }

    @Test
    fun `repos markers in the frontmatter do not count in 0_3`() {
        val markers = "${OkfIndexRenderer.REPOS_START}\n${OkfIndexRenderer.REPOS_END}"
        fun text(version: OkfVersion, block: String) =
            "---\nokf_version: \"${version.value}\"\ndescription: |\n${markers.prependIndent("  ")}\n---\n# Docs\n\n" +
                "${OkfIndexRenderer.REPOS_START}\n$block${OkfIndexRenderer.REPOS_END}\n"
        val e = assertThrows<OkfException> { OkfIndexRenderer.replaceReposBlock(text(OkfVersion.V0_2, ""), "NEW") }
        assertTrue("(found 2 start / 2 end marker line(s))" in e.message.orEmpty(), e.message)
        val v03 = text(OkfVersion.V0_3, "old\n")
        assertEquals(text(OkfVersion.V0_3, "NEW\n"), OkfIndexRenderer.replaceReposBlock(v03, "NEW", OkfVersion.V0_3))
        assertEquals(
            "${OkfIndexRenderer.REPOS_START}\nNEW\n${OkfIndexRenderer.REPOS_END}",
            OkfIndexRenderer.replaceReposBlock(markers, "NEW", OkfVersion.V0_3),
        )
        for (unclosed in listOf("---\n$markers", "---\n$markers\n", "---\n${OkfIndexRenderer.REPOS_START}")) {
            val none = assertThrows<OkfException> { OkfIndexRenderer.replaceReposBlock(unclosed, "NEW", OkfVersion.V0_3) }
            assertTrue("(found 0 start / 0 end marker line(s))" in none.message.orEmpty(), none.message)
        }

        val hub = TestConfigs.SR.copy(satellites = listOf(SATELLITE))
        write("index.md", text(OkfVersion.V0_3, OkfIndexRenderer.renderReposBlock(hub.satellites, hub.indexCommand) + "\n"))
        assertEquals(emptyList<String>(), OkfChecker.check(root, hub, strict = true, now = NOW, version = OkfVersion.V0_3).problems)
    }

    @Test
    fun `bundle that uses every family of 0_3 fields passes`() {
        write(
            "index.md",
            """
            ---
            okf_version: "0.3"
            title: Harbour reports
            description: Berth usage and the queries that compute it.
            license: CC0-1.0
            ---
            # Reports

            * [Berth usage](/reports/berth-usage.md) - Share of the day a berth is taken.
            """,
        )
        write("log.md", "# Log\n\n## 2026-09-20\n* **Update**: new query.\n\n## 2026-09-01\n* **Creation**: first report.\n")
        write(
            "reports/berth-usage.md",
            """
            ---
            type: Metric
            title: Berth usage
            description: Share of the day a berth is taken.
            tags: [harbour, usage]
            status: stable
            generated: { by: report-agent/2, at: "2026-09-20T08:00:00Z" }
            verified:
              - { by: "human:harbour-master", at: 2026-09-21 }
            stale_after: "2027-01-31T00:00:00+01:00"
            sources:
              - id: rules
                resource: https://harbour.example/rules
                title: Berth rules
            x-owner: operations
            ---
            # Definition

            Taken hours over open hours,[^rules] computed by the [query][usage].

            [^rules]: Berth rules

            [usage]: /queries/usage.md "The query"
            """,
        )
        write(
            "queries/usage.md",
            """
            ---
            type: Attested Computation
            title: Berth usage query
            description: Computes berth usage for one day.
            tags: harbour
            status: stable
            runtime: sqlite
            parameters:
              - { name: day, type: date, required: true }
            executor:
              resource: /references/run-query.md
              receipt: [run_id, result]
            attester:
              resource: /references/compare.py
            generated: { by: report-agent/2, at: "2026-09-20T08:00:00.5Z" }
            verified: { by: "process:nightly", at: "2026-09-22t03:00:00z" }
            sources:
              - { id: log, resource: https://harbour.example/log, usage_count: 40, last_modified: 2026-09-19 }
            usage_window: { from: 2026-09-01, to: 2026-09-19 }
            ---
            # Computation

            ```sql
            SELECT SUM(taken) / SUM(open) FROM berths WHERE day = @day
            ```
            """,
        )
        write(
            "queries/usage-old.md",
            "---\ntype: Attested Computation\nstatus: deprecated\nsuperseded_by: /queries/usage.md\nstale_after:\n---\n# Old query\n",
        )
        write("references/run-query.md", "---\ntype: Guide\n---\n# Run\n\nRun it as the [query](../queries/usage.md) says.\n")
        write("references/compare.py", "print('equal')\n")
        val files = root.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }.toList()
        val config = TestConfigs.SR.copy(extraTypes = listOf("Metric", "Attested Computation"))
        fun check(version: OkfVersion) = OkfChecker.check(
            root,
            config,
            strict = true,
            now = NOW,
            refs = OkfRefChecker(RepoIndex(files), "docs", version = version),
            refsStrict = true,
            version = version,
        )
        val v03 = check(OkfVersion.V0_3)
        assertEquals(emptyList<String>(), v03.problems)
        assertEquals(emptyList<String>(), v03.warnings)
        assertEquals(4, v03.validated)
        assertEquals(2, v03.refsChecked)

        val v02 = check(OkfVersion.V0_2)
        assertEquals(1, v02.refsChecked)
        assertEquals(
            listOf(
                "index.md: okf_version must be the string \"0.2\" or \"0.3\" (quoted), got '0.3'",
                "index.md: bundle-root index.md frontmatter may only hold okf_version, found also: [description, license, title]",
                "reports/berth-usage.md: verified[0].at '2026-09-21' must be an ISO-8601 datetime with offset or Z " +
                    "(e.g. 2026-09-25T00:00:00Z); a date alone is not accepted",
            ),
            v02.problems,
        )
    }

    private fun write(path: String, text: String) {
        root.resolve(path).apply { parentFile.mkdirs() }.writeText(text.trimIndent())
    }

    private fun check(version: OkfVersion, writeIndexes: Boolean = true): OkfCheckResult {
        val config = TestConfigs.SR
        root.resolve("index.md").writeText("---\nokf_version: \"${version.value}\"\n---\n# Docs\n")
        if (writeIndexes) {
            root.resolve("adr").takeIf(File::isDirectory)?.let {
                it.resolve("index.md").writeText(
                    OkfIndexRenderer.renderAdrIndex(it, config.indexCommand, config.indexLanguage, config.adrReadmeLink, version),
                )
            }
            root.resolve("features").takeIf(File::isDirectory)?.let {
                it.resolve("index.md").writeText(OkfIndexRenderer.renderFeaturesIndex(it, config.indexCommand, config.indexLanguage, version))
            }
        }
        return OkfChecker.check(root, config, strict = false, now = NOW, version = version)
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-09-25T00:00:00Z")
        val SATELLITE = Satellite("sat-a", "Satellite A", "https://example.com/sat-a/docs/index.md")
        const val GUIDE = "---\ntype: Guide\n---\n# Guide\n"
        const val BLOG = "---\ntype: Blog\n---\n# Blog\n"
        const val FEATURE = "---\ntype: Feature Record\ntitle: Wip\n---\n# Wip\n"
        const val NOT_A_TYPE =
            "type 'Blog' is not in the taxonomy [ADR, Convention, Feature Record, Guide, Plan, Product Spec, Risk Register, Satellite Note]"
    }
}
