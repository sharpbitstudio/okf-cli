package com.sharpbitstudio.okf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OkfImpactRequiredTest {
    @Test
    fun `new and changed files without a document are findings, others are not`() {
        val result = evaluate(
            added = listOf("src/a/New.kt", "src/doc/New.kt", "test/New.kt"),
            changed = listOf("src/a/Old.kt", "src/doc/Old.kt", "lib/Old.kt"),
            deleted = listOf("src/a/Gone.kt"),
        )
        assertEquals(
            listOf(
                "src/a/: 1 new file that no document covers (New.kt) — add it to the `code_paths` of the document that describes it, or write one",
                "src/a/: 1 changed file that no document covers (Old.kt) — document it, or add a commit trailer " +
                    "`Docs-Impact: undocumented — <why>`",
            ),
            messages(result),
        )
        assertEquals(listOf("src/a/New.kt", "src/a/Old.kt"), required(result).map { it.file })
        assertEquals(DocsRequiredResult(2, emptyList(), listOf("src/a/New.kt", "src/a/Old.kt")), result.docsRequired)
    }

    @Test
    fun `without the rule there is no result and no finding`() {
        val result = OkfImpact.evaluate(DOCS, "docs", listOf("src/a/New.kt"), emptyList(), emptySet(), { emptyList() }, { a, b -> a == b })
        assertEquals(null, result.docsRequired)
        assertEquals(emptyList<ImpactFinding>(), result.findings)
    }

    @Test
    fun `a trailer acknowledges a changed file, never a new one`() {
        val result = evaluate(
            added = listOf("src/a/New.kt"),
            changed = listOf("src/a/Old.kt", "src/b/Old.kt"),
            commits = listOf(commit(C1, "Change\n\nDocs-Impact: UnDocumented - small fix")),
            touchers = mapOf("src/a/New.kt" to listOf(C1), "src/a/Old.kt" to listOf(C1), "src/b/Old.kt" to listOf(C1)),
        )
        assertEquals(
            listOf("src/a/: 1 new file that no document covers (New.kt) — add it to the `code_paths` of the document that describes it, or write one"),
            messages(result),
        )
        assertEquals(listOf("[no document, acknowledged: 1111111] src/a/Old.kt, src/b/Old.kt"), acknowledged(result))
    }

    @Test
    fun `a trailer covers the changes before it, not the ones after it`() {
        val trailer = "Docs-Impact: undocumented — small fix"
        val before = evaluate(
            changed = listOf("src/a/Old.kt"),
            commits = listOf(commit(C2, "Note\n\n$trailer"), commit(C1, "Change")),
            touchers = mapOf("src/a/Old.kt" to listOf(C1)),
        )
        assertEquals(emptyList<String>(), messages(before))
        assertEquals(listOf("[no document, acknowledged: 2222222] src/a/Old.kt"), acknowledged(before))

        val after = evaluate(
            changed = listOf("src/a/Old.kt"),
            commits = listOf(commit(C2, "Change"), commit(C1, "Note\n\n$trailer")),
            touchers = mapOf("src/a/Old.kt" to listOf(C2)),
        )
        assertEquals(listOf(changed("src/a/", "Old.kt")), messages(after), "the trailer saw no change of the file")

        val between = evaluate(
            changed = listOf("src/a/Old.kt"),
            commits = listOf(commit(C3, "Again"), commit(C2, "Note\n\n$trailer"), commit(C1, "Change")),
            touchers = mapOf("src/a/Old.kt" to listOf(C3, C1)),
        )
        assertEquals(
            listOf(
                "src/a/: 1 changed file that no document covers (Old.kt), acknowledged by commit 2222222 only for the changes it could see — " +
                    "document it, or add a commit trailer `Docs-Impact: undocumented — <why>`",
            ),
            messages(between),
        )
    }

    @Test
    fun `uncommitted changes are not acknowledged`() {
        fun result(touchers: List<String>) = evaluate(
            changed = listOf("src/a/Old.kt"),
            commits = listOf(commit(C1, "Change\n\nDocs-Impact: undocumented — small fix")),
            touchers = mapOf("src/a/Old.kt" to touchers),
            uncommitted = setOf("src/a/Old.kt"),
        )
        assertEquals(listOf(changed("src/a/", "Old.kt")), messages(result(emptyList())))
        assertEquals(listOf(changed("src/a/", "Old.kt", partly = "1111111")), messages(result(listOf(C1))))
    }

    @Test
    fun `parallel trailers cover a file only together, the newest one that saw a change names it`() {
        // C1 and C2 are parallel, C3 merges them.
        fun result(vararg trailers: String) = evaluate(
            changed = listOf("src/a/Both.kt", "src/a/First.kt"),
            commits = listOf(C3, C2, C1).map { commit(it, if (it in trailers) "x\n\nDocs-Impact: undocumented — y" else "x") },
            touchers = mapOf("src/a/Both.kt" to listOf(C2, C1), "src/a/First.kt" to listOf(C1)),
            parents = mapOf(C3 to listOf(C1, C2)),
        )
        val together = result(C1, C2)
        assertEquals(emptyList<String>(), messages(together))
        assertEquals(
            listOf("[no document, acknowledged: 2222222] src/a/Both.kt", "[no document, acknowledged: 1111111] src/a/First.kt"),
            acknowledged(together),
        )
        assertEquals(
            listOf(changed("src/a/", "Both.kt", partly = "1111111")),
            messages(result(C1)),
        )
        assertEquals(
            listOf(changed("src/a/", "First.kt"), changed("src/a/", "Both.kt", partly = "2222222")),
            messages(result(C2)),
        )
        assertEquals(listOf("[no document, acknowledged: 3333333] src/a/Both.kt, src/a/First.kt"), acknowledged(result(C1, C2, C3)))
    }

    @Test
    fun `a changed file that no commit touched is acknowledged by the newest trailer`() {
        val result = evaluate(
            changed = listOf("src/a/Old.kt"),
            commits = listOf(C2, C1).map { commit(it, "x\n\nDocs-Impact: undocumented — y") },
        )
        assertEquals(listOf("[no document, acknowledged: 2222222] src/a/Old.kt"), acknowledged(result))
    }

    @Test
    fun `none leaves files without a document alone, undocumented leaves documents alone`() {
        val touchers = mapOf("src/a/Old.kt" to listOf(C1), "src/doc/Old.kt" to listOf(C1))
        fun result(trailers: String) =
            evaluate(changed = touchers.keys.toList(), commits = listOf(commit(C1, "Change\n\n$trailers")), touchers = touchers)

        val none = result("Docs-Impact: none — small fix")
        assertEquals(listOf(changed("src/a/", "Old.kt")), none.findings.map { it.message })
        assertEquals(listOf("[acknowledged: 1111111] docs/doc.md <- src/doc/Old.kt"), none.entries.map { it.line() })

        val undocumented = result("Docs-Impact: undocumented — small fix")
        assertEquals(listOf("docs/doc.md"), undocumented.findings.map { it.doc })
        assertEquals(listOf("[NOT UPDATED] docs/doc.md <- src/doc/Old.kt"), undocumented.entries.map { it.line() })
        assertEquals(listOf("[no document, acknowledged: 1111111] src/a/Old.kt"), acknowledged(undocumented))

        assertEquals(emptyList<ImpactFinding>(), result("Docs-Impact: none — x\nDocs-Impact: undocumented — y").findings)
    }

    @Test
    fun `an invalid undocumented trailer is a finding and acknowledges nothing`() {
        fun findings(trailer: String, docs: List<RefDoc> = DOCS) = evaluate(
            changed = listOf("src/a/Old.kt", "src/doc/Old.kt"),
            commits = listOf(commit(C1, "Change\n\nDocs-Impact: $trailer")),
            docs = docs,
        ).findings.map { it.message.substringBefore(" although") }

        fun expected(message: String) = listOf("commit 1111111: `Docs-Impact: $message", "not updated", changed("src/a/", "Old.kt"))

        val reason = "`undocumented` requires a reason (`Docs-Impact: undocumented — <why it needs no document>`)"
        assertEquals(expected("undocumented`: $reason"), findings("undocumented"))
        assertEquals(expected("Undocumented —`: $reason"), findings("Undocumented —"))
        listOf("undocumented, doc — x", "doc, undocumented", "undocumented, none — x", "none, undocumented — x").forEach {
            assertEquals(expected("$it` combines `undocumented` with other values — write it in a trailer of its own"), findings(it))
        }
        val named = DOCS + RefDoc("undocumented.md", "---\ntype: Guide\n---\n# U\n")
        assertEquals(listOf("not updated", changed("src/a/", "Old.kt")), findings("undocumented.md — x", named), "a document ID")
    }

    @Test
    fun `the hint for a document named undocumented works as a trailer`() {
        listOf("undocumented", "Undocumented").forEach { name ->
            val docs = listOf(doc("$name.md", type = "Guide", glob = "src/**"))
            val changed = listOf("src/a/Old.kt")
            fun hint(result: ImpactResult) =
                result.findings.single().message.substringAfter("commit trailer `").substringBefore("`")

            val hinted = hint(evaluate(changed = changed, docs = docs))
            assertEquals("Docs-Impact: $name.md — <why it stays valid>", hinted)
            val acknowledged = evaluate(changed = changed, docs = docs, commits = listOf(commit(C1, "x\n\n$hinted")))
            assertEquals(emptyList<ImpactFinding>(), acknowledged.findings)
            assertEquals(
                listOf("[acknowledged: 1111111] docs/$name.md <- src/a/Old.kt"),
                acknowledged.entries.map { it.line() },
            )

            val withoutTheRule =
                OkfImpact.evaluate(docs, "docs", changed, emptyList(), emptySet(), { emptyList() }, { a, b -> a == b })
            assertEquals("Docs-Impact: $name — <why it stays valid>", hint(withoutTheRule))
        }
    }

    @Test
    fun `without the rule undocumented is a document ID`() {
        fun findings(docs: List<RefDoc>) = OkfImpact.evaluate(
            docs, "docs", emptyList(), listOf(commit(C1, "x\n\nDocs-Impact: undocumented")), emptySet(), { emptyList() }, { a, b -> a == b },
        ).findings
        assertEquals(
            listOf("commit 1111111: `Docs-Impact: undocumented`: unknown document ID 'undocumented'"),
            findings(DOCS).map { it.toString().substringBefore(" — use ") },
        )
        assertEquals(emptyList<ImpactFinding>(), findings(listOf(RefDoc("undocumented.md", "# U\n"))))
    }

    @Test
    fun `findings are grouped by directory and kind`() {
        val trailer = "x\n\nDocs-Impact: undocumented — y"
        val result = evaluate(
            added = listOf("Root.kt", "src/b/C.kt", "src/b/B.kt", "src/b/A.kt") + (10..69).map { "src/c/F$it.kt" },
            changed = listOf("src/a/Old.kt", "src/b/D.kt", "src/b/F.kt", "src/b/E.kt", "src/b/P1.kt", "src/b/P2.kt"),
            commits = listOf(commit(C3, "x"), commit(C2, trailer), commit(C1, trailer)),
            touchers = mapOf("src/b/P1.kt" to listOf(C3, C1), "src/b/P2.kt" to listOf(C3, C2)) +
                listOf("src/a/Old.kt", "src/b/D.kt", "src/b/E.kt", "src/b/F.kt").associateWith { listOf(C3) },
            parents = mapOf(C3 to listOf(C2, C1)),
            requiredFor = listOf("**"),
        )
        assertEquals(
            listOf(
                "./: 1 new file that no document covers (Root.kt) — add it to the `code_paths` of the document that describes it, or write one",
                changed("src/a/", "Old.kt"),
                "src/b/: 3 new files that no document covers (A.kt, B.kt, C.kt) — add them to the `code_paths` of the document that " +
                    "describes them, or write one",
                "src/b/: 3 changed files that no document covers (D.kt, E.kt, F.kt) — document them, or add a commit trailer " +
                    "`Docs-Impact: undocumented — <why>`",
                changed("src/b/", "P2.kt", partly = "2222222"),
                changed("src/b/", "P1.kt", partly = "1111111"),
                "src/c/: 60 new files that no document covers (F10.kt, F11.kt, F12.kt (+57 more)) — add them to the `code_paths` of the " +
                    "document that describes them, or write one",
            ),
            messages(result),
        )
        assertEquals(
            listOf("Root.kt", "src/a/Old.kt", "src/b/A.kt", "src/b/D.kt", "src/b/P2.kt", "src/b/P1.kt", "src/c/F10.kt"),
            required(result).map { it.file },
        )
    }

    @Test
    fun `an acknowledged line lists at most three files`() {
        val files = (1..5).map { "src/a/F$it.kt" }
        val result = evaluate(changed = files, commits = listOf(commit(C1, "x\n\nDocs-Impact: undocumented — y")))
        assertEquals(listOf("[no document, acknowledged: 1111111] src/a/F1.kt, src/a/F2.kt, src/a/F3.kt (+2 more)"), acknowledged(result))
    }

    @Test
    fun `a new file that only an ADR matches gives both findings, the trailer finding first`() {
        val adr = doc("adr/ADR-007-x.md", type = "ADR", glob = "src/a/**")
        val result = evaluate(
            added = listOf("src/a/New.kt", "src/a/Other.kt"),
            commits = listOf(commit(C1, "x\n\nDocs-Impact: undocumented")),
            docs = listOf(adr),
        )
        assertEquals(
            listOf(
                "commit 1111111: `Docs-Impact: undocumented`: `undocumented` requires a reason " +
                    "(`Docs-Impact: undocumented — <why it needs no document>`)",
                "docs/adr/ADR-007-x.md: not updated although code it covers changed (src/a/New.kt, src/a/Other.kt) — update it (a `verified.at` " +
                    "bump counts once the content is re-checked) or add a commit trailer `Docs-Impact: ADR-007 — <why it stays valid>`",
                "src/a/: 2 new files that no document covers (New.kt, Other.kt) — add them to the `code_paths` of the document that " +
                    "describes them, or write one; `docs/adr/ADR-007-x.md` matches but does not count: type is ADR",
            ),
            result.findings.map(ImpactFinding::toString),
        )
    }

    @Test
    fun `at most three near misses are named, by path`() {
        fun tail(count: Int): String {
            val docs = (count downTo 1).map { doc("p$it.md", type = "Plan", glob = "src/a/**") } +
                doc("other.md", type = "Plan", glob = "src/b/**")
            return evaluate(changed = listOf("src/a/A.kt", "src/a/B.kt"), docs = docs).findings.single { it.doc == null }.message.substringAfter("<why>`")
        }
        fun miss(i: Int) = "; `docs/p$i.md` matches but does not count: type is Plan"
        assertEquals("", tail(0))
        assertEquals(miss(1), tail(1))
        assertEquals(miss(1) + miss(2) + miss(3), tail(3))
        assertEquals(miss(1) + miss(2) + miss(3) + " (+2 more)", tail(5))
    }

    @Test
    fun `control characters in names are escaped, the file of the annotation is the real path`() {
        // A final `**` does not match a path with a line break.
        val glob = "src/**/*.kt"
        val name = "src/a\tb/N\n1.kt"
        val plan = doc("x\u2028y.md", type = "Plan", glob = glob)
        val new = evaluate(added = listOf(name), docs = listOf(plan), requiredFor = listOf(glob)).findings.single { it.doc == null }
        assertEquals(
            "src/a\\u0009b/: 1 new file that no document covers (N\\u000a1.kt) — add it to the `code_paths` of the document that describes it, " +
                "or write one; `docs/x\\u2028y.md` matches but does not count: type is Plan",
            new.message,
        )
        assertEquals(name, new.file)
        val result = evaluate(
            changed = listOf(name),
            commits = listOf(commit(C1, "x\n\nDocs-Impact: undocumented — y")),
            requiredFor = listOf(glob),
        )
        assertEquals(listOf("[no document, acknowledged: 1111111] src/a\\u0009b/N\\u000a1.kt"), acknowledged(result))
        val invalid = evaluate(commits = listOf(commit(C1, "x\n\nDocs-Impact: undocumented, a\tb")))
        assertEquals(
            listOf("commit 1111111: `Docs-Impact: undocumented, a\\u0009b` combines `undocumented` with other values — write it in a trailer of its own"),
            invalid.findings.map { it.message },
        )
    }

    private fun changed(directory: String, name: String, partly: String? = null) =
        "$directory: 1 changed file that no document covers ($name)" +
            partly?.let { ", acknowledged by commit $it only for the changes it could see" }.orEmpty() +
            " — document it, or add a commit trailer `Docs-Impact: undocumented — <why>`"

    private fun required(result: ImpactResult) = result.findings.filter { it.file != null }

    private fun messages(result: ImpactResult) = required(result).map(ImpactFinding::toString)

    private fun acknowledged(result: ImpactResult) = result.docsRequired!!.acknowledged.map { it.line() }

    /** [commits] newest first; [parents] is their history, by default a linear one. */
    private fun evaluate(
        added: List<String> = emptyList(),
        changed: List<String> = emptyList(),
        deleted: List<String> = emptyList(),
        commits: List<ImpactCommit> = emptyList(),
        touchers: Map<String, List<String>> = emptyMap(),
        uncommitted: Set<String> = emptySet(),
        parents: Map<String, List<String>> = commits.zipWithNext { newer, older -> newer.sha to listOf(older.sha) }.toMap(),
        docs: List<RefDoc> = DOCS,
        requiredFor: List<String> = listOf("src/**"),
    ): ImpactResult {
        fun isAncestorOrSelf(a: String, b: String): Boolean = a == b || parents[b].orEmpty().any { isAncestorOrSelf(a, it) }
        return OkfImpact.evaluate(
            docs,
            "docs",
            added + changed + deleted,
            commits,
            uncommitted,
            { touchers[it].orEmpty() },
            ::isAncestorOrSelf,
            docsRequired = DocsRequired(OkfCoverage(requiredFor, emptyList(), "docs", docs), added.toSet(), (added + changed).toSet()),
        )
    }

    private fun commit(sha: String, message: String) = ImpactCommit(sha, message)

    private companion object {
        const val C1 = "1111111111"
        const val C2 = "2222222222"
        const val C3 = "3333333333"

        fun doc(path: String, type: String, glob: String) =
            RefDoc(path, "---\ntype: $type\ntitle: T\ndescription: D\ncode_paths: [\"$glob\"]\n---\n# T\n\ntext\n")

        val DOCS = listOf(doc("doc.md", type = "Guide", glob = "src/doc/**"))
    }
}
