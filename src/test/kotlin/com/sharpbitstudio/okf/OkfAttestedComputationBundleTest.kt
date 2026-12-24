package com.sharpbitstudio.okf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant

class OkfAttestedComputationBundleTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `metric that links two attested computations passes the strict check with its types in extra_types`() {
        write("index.md", INDEX)
        write("metrics/bread.md", METRIC)
        write("computations/loaves.md", LOAVES)
        write("computations/waste.md", WASTE)
        write("references/runs/sqlite.md", "---\ntype: Guide\n---\n# Run a query on the till database\n")
        write("references/runs/shell.md", "---\ntype: Guide\n---\n# Run the oven script\n")
        write("references/checks/same_query.py", "print('same')\n")
        write("references/checks/same_script.py", "print('same')\n")

        val types = listOf("Metric", "Attested Computation")
        val result = check("2026-05-01T00:00:00Z", types)
        assertEquals(emptyList<String>(), result.problems)
        assertEquals(
            listOf("computations/waste.md: stale_after 2026-04-10T00:00:00Z has been reached — review and re-verify the content."),
            result.warnings,
        )
        assertEquals(5, result.validated)
        assertEquals(2, result.refsChecked)
        assertEquals(emptyList<String>(), check("2026-04-09T23:59:59Z", types).warnings)

        val notAType = "is not in the taxonomy [ADR, Convention, Feature Record, Guide, Plan, Product Spec, Risk Register, Satellite Note]"
        assertEquals(
            listOf(
                "computations/loaves.md: type 'Attested Computation' $notAType",
                "computations/waste.md: type 'Attested Computation' $notAType",
                "metrics/bread.md: type 'Metric' $notAType",
            ),
            check("2026-05-01T00:00:00Z", emptyList()).problems,
        )
    }

    private fun check(now: String, extraTypes: List<String>): OkfCheckResult {
        val files = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }.toList()
        return OkfChecker.check(
            dir.resolve("bakery"),
            TestConfigs.SR.copy(docsRoot = "bakery", extraTypes = extraTypes),
            strict = true,
            now = Instant.parse(now),
            refs = OkfRefChecker(RepoIndex(files), "bakery", version = OkfVersion.V0_3),
            refsStrict = true,
        )
    }

    private fun write(path: String, text: String) {
        dir.resolve("bakery").resolve(path).apply { parentFile.mkdirs() }.writeText(text.trimIndent())
    }

    private companion object {
        const val INDEX = """
            ---
            okf_version: "0.3"
            title: Corner bakery
            description: What the bakery sells and throws away, and how both are counted.
            license: CC0-1.0
            ---
            # Metrics

            * [Bread per week](metrics/bread.md) - Loaves sold and thrown away.
        """

        const val METRIC = """
            ---
            type: Metric
            title: Bread per week
            description: Loaves sold and thrown away in one week.
            tags: [bakery, bread]
            status: stable
            generated: { by: counting-agent/3, at: "2026-03-02T06:15:00Z" }
            verified: { by: "human:head-baker", at: "2026-03-04T05:00:00Z" }
            stale_after: "2026-09-01T00:00:00Z"
            sources:
              - id: shelf-rules
                resource: https://bakery.example/shelf-rules
                title: Shelf rules
            ---
            # Bread per week

            Two numbers: the [loaves sold](../computations/loaves.md) and the
            [loaves thrown away](../computations/waste.md). A loaf leaves the shelf after one day.[^shelf-rules]

            [^shelf-rules]: Shelf rules
        """

        const val LOAVES = """
            ---
            type: Attested Computation
            title: Loaves sold
            description: Counts the loaves on the till receipts of one week.
            tags: [bakery, sales]
            status: stable
            runtime: sqlite
            parameters:
              - { name: week, type: string, required: true }
            executor:
              resource: /references/runs/sqlite.md
              receipt: [run, query, count]
            attester:
              resource: /references/checks/same_query.py
            generated: { by: counting-agent/3, at: "2026-03-01T06:00:00Z" }
            verified: { by: "human:head-baker", at: "2026-03-04T05:00:00Z" }
            stale_after: "2026-09-01T00:00:00Z"
            sources:
              - id: till
                resource: https://bakery.example/till
                title: Till receipts
                author: "team:counter"
                usage_count: 12
                last_modified: "2026-02-27T18:00:00Z"
            usage_window: { from: "2026-02-01T00:00:00Z", to: "2026-02-28T00:00:00Z" }
            ---
            # Computation

            ```sql
            SELECT COUNT(*) FROM receipt_lines WHERE item = 'loaf' AND week = @week
            ```

            Every loaf is on a receipt.[^till]

            [^till]: Till receipts
        """

        const val WASTE = """
            ---
            type: Attested Computation
            title: Loaves thrown away
            description: Loaves baked in one week minus the loaves sold.
            tags: [bakery, waste]
            status: stable
            runtime: shell
            parameters:
              - { name: week, type: string, required: true }
              - { name: oven, type: string, required: false }
            executor:
              resource: /references/runs/shell.md
              receipt: [run, script, count]
            attester:
              resource: /references/checks/same_script.py
            generated: { by: counting-agent/3, at: "2026-03-01T06:00:00Z" }
            verified: { by: "process:sunday-count", at: "2026-03-08T20:00:00Z" }
            stale_after: "2026-04-10T00:00:00Z"
            ---
            # Computation

            ```sh
            count-loaves --week {{ week }} --oven {{ oven }}
            ```
        """
    }
}
