package com.sharpbitstudio.okf

class OkfCoverage(
    requiredFor: List<String>,
    requiredExcept: List<String>,
    private val bundlePath: String,
    docs: List<RefDoc>,
    version: OkfVersion = OkfVersion.V0_2,
) {
    /** [doc] is repo-relative. */
    data class NearMiss(val doc: String, val reason: String)

    /** [doc] is repo-relative; [reason] says why the document does not count, `null` when it does. */
    data class MatchingDocument(val doc: String, val reason: String?)

    private class Document(val path: String, val globs: List<OkfGlob>, val problem: String?) {
        fun matches(file: String) = globs.any { it.matches(file) }
    }

    private val requiredFor = requiredFor.map(OkfGlob::compile)
    private val requiredExcept = requiredExcept.map(OkfGlob::compile)
    private val documents = docs.sortedBy { it.path }.mapNotNull { document(it, version) }

    fun requiresDocument(file: String): Boolean =
        isCode(file) && requiredFor.any { it.matches(file) } && requiredExcept.none { it.matches(file) }

    fun isCovered(file: String): Boolean = documents.any { it.problem == null && it.matches(file) }

    fun nearMisses(file: String): List<NearMiss> =
        documents.mapNotNull { doc -> doc.problem?.takeIf { doc.matches(file) }?.let { NearMiss(doc.path, it) } }

    fun documentsFor(file: String): List<MatchingDocument> =
        documents.filter { it.matches(file) }.map { MatchingDocument(it.path, it.problem) }.sortedBy { it.reason != null }

    /** The `docs_required_for` globs that match none of [files], exceptions left aside. */
    fun unmatched(files: Collection<String>): List<String> {
        val code = files.filter(::isCode)
        return requiredFor.filter { glob -> code.none(glob::matches) }.map { it.pattern }
    }

    internal fun unmatchedProblems(files: Collection<String>): List<String> =
        unmatched(files).map {
            "${OkfConfig.FILE_NAME}: ${OkfConfig.DOCS_REQUIRED_FOR} '${OkfRefChecker.printable(it)}' matches no file in the repo"
        }

    private fun isCode(file: String) = file != bundlePath && !file.startsWith("$bundlePath/")

    private fun document(doc: RefDoc, version: OkfVersion): Document? {
        val fm = OkfFrontmatter.parse(doc.text, version) as? Frontmatter.Present ?: return null
        val globs = OkfCodePaths.globs(fm)?.mapNotNull { runCatching { OkfGlob.compile(it) }.getOrNull() }
        if (globs.isNullOrEmpty()) return null
        return Document(if (bundlePath.isEmpty()) doc.path else "$bundlePath/${doc.path}", globs, problem(doc, fm))
    }

    companion object {
        private val STATUSES_THAT_DO_NOT_COUNT = setOf("deprecated", "draft")
        private val TYPES_THAT_DO_NOT_COUNT = setOf("ADR", "Plan", "Risk Register")

        private fun problem(doc: RefDoc, fm: Frontmatter.Present): String? {
            val status = fm.string("status")
            val type = fm.string("type")
            return when {
                status in STATUSES_THAT_DO_NOT_COUNT -> "status is $status"
                type == null -> "type is missing"
                type in TYPES_THAT_DO_NOT_COUNT -> "type is $type"
                OkfChecker.ADR_PATH.matches(doc.path) -> "it is named like an ADR"
                !isText(fm.data["title"]) -> "title is missing or not a string"
                !isText(fm.data["description"]) -> "description is missing or not a string"
                !hasText(OkfFrontmatter.body(doc.text)) -> "the body has no text"
                else -> null
            }
        }

        private fun isText(value: Any?) = value is String && value.isNotBlank()

        internal fun hasText(body: String): Boolean {
            val fences = OkfMarkdown.FenceReader()
            var inComment = false

            fun outsideComments(line: String) = buildString {
                var at = 0
                while (true) {
                    if (inComment) {
                        val end = line.indexOf(OkfMarkdown.COMMENT_END, at)
                        if (end < 0) break
                        inComment = false
                        at = end + OkfMarkdown.COMMENT_END.length
                    }
                    val start = line.indexOf("<!--", at)
                    append(line, at, if (start < 0) line.length else start)
                    if (start < 0) break
                    inComment = true
                    at = start + 2 // Not 4: `<!-->` and `<!--->` are complete comments.
                }
            }

            return body.split('\n').any { line ->
                when (if (inComment) FenceLine.OUTSIDE else fences.next(line)) {
                    FenceLine.MARKER -> false
                    FenceLine.CONTENT -> hasLetterOrDigit(line)
                    FenceLine.OUTSIDE -> outsideComments(line).let { hasLetterOrDigit(it) && !OkfMarkdown.isAtxHeading(it) }
                }
            }
        }

        private fun hasLetterOrDigit(line: String) = line.codePoints().anyMatch(Character::isLetterOrDigit)
    }
}
