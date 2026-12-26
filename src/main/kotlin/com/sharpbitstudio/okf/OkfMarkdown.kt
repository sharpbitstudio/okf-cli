package com.sharpbitstudio.okf

import java.util.BitSet

/** An inline code span on one line: its content (CommonMark-trimmed) and the 0-based column of the opener. */
data class CodeSpan(val content: String, val column: Int)

/** An inline link or image on one line: its target as written and the columns of its `[text]` (brackets included). */
data class MdLink(val target: String, val text: IntRange)

/** [line] is 1-based. */
internal data class MdHeading(val line: Int, val text: String)

/** [label] is normalized ([OkfMarkdown.normalizeLabel]). */
internal data class MdDefinition(val label: String, val target: String)

internal enum class FenceLine { OUTSIDE, MARKER, CONTENT }

/** The few Markdown structures the OKF checks need, recognized line by line, without a full CommonMark parser. */
object OkfMarkdown {
    /** Opening line of a fenced code block (CommonMark: up to 3 spaces of indent, 3+ backticks or tildes). */
    private val FENCE_OPEN = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")

    /** One block-quote container level: up to 3 spaces of indent, `>`, one optional space. */
    private val QUOTE_LEVEL = Regex(""" {0,3}> ?""")

    private val QUOTE_OR_LIST_MARKER = Regex(""" {0,3}(?:>[ \t]?|(?:[-*+]|[0-9]{1,9}[.)])[ \t])""")

    private val ATX_HEADING = Regex("""^ {0,3}#{1,6}(?![^ \t])""")

    private val SETEXT_UNDERLINE = Regex(""" {0,3}(?:=+|-+)[ \t]*""")

    private val LEVEL_2_HEADING = Regex("""^ {0,3}##(?![^ \t])""")

    /** A run of backticks (opener or closer of an inline code span). */
    private val BACKTICK_RUN = Regex("""`+""")

    /** Parenthesis nesting depth a bare link destination may use (CommonMark: balanced parentheses). */
    private const val DEST_PAREN_DEPTH = 3

    internal const val COMMENT_END = "-->"

    /**
     * A bare link destination: no whitespace, parentheses only balanced (`foo(bar).md`), up to [DEST_PAREN_DEPTH] deep,
     * of any length. The repetitions are possessive (`*+`, `++`): java.util.regex repeats a group greedily by
     * recursion, one level per repetition, so a long destination (an inline base64 image) overflowed the stack; a
     * possessive repetition runs as a loop. It matches what a greedy one would: a destination splits into characters
     * and balanced groups in one way only, and what follows it in [INLINE_LINK] starts with whitespace or `)`, which
     * never comes where a shorter split would end.
     */
    private val BARE_DEST = (1..DEST_PAREN_DEPTH)
        .fold("""[^()\s]""") { inner, _ -> """(?:[^()\s]|\($inner*+\))""" } + "++"

    /**
     * Inline link or image `[text](target "title")`; group 1 is the `[text]`, group 2 the target, bare or in `<…>`.
     * Nested brackets in the link text are not supported.
     */
    private val INLINE_LINK = Regex("""!?(\[[^\]]*])\(\s*(<[^>]*>|$BARE_DEST)(?:\s+(?:"[^"]*"|'[^']*'))?\s*\)""")

    private val DEFINITION = Regex(
        """ {0,3}\[([^\[\]]+)]:[ \t]*(<[^<>]*>|(?!<)$BARE_DEST)(?:[ \t]+(?:"[^"]*"|'[^']*'|\([^()]*\)))?[ \t]*""",
    )

    private val REFERENCE = Regex("""(\[[^\[\]]*])(\[[^\[\]]*])?""")

    private val BLANKS = Regex("""\s+""")

    private val COMMENT_OPEN = Regex("""^ {0,3}<!--""")

    /**
     * Blanks out fenced code blocks (``` / ~~~, fence lines included) so examples inside them are
     * not taken as content; line structure is kept, so `^`-anchored patterns and line numbers still
     * work. Fences inside block quotes (lines prefixed with `>`, possibly nested) are recognized
     * too; such a fence ends at its closing fence or where the enclosing quote ends (a line with
     * fewer `>` levels). An unclosed fence runs to the end of the text (as in CommonMark).
     */
    fun stripFencedBlocks(markdown: String): String {
        val fences = FenceReader()
        return markdown.split('\n').joinToString("\n") { line -> if (fences.next(line) == FenceLine.OUTSIDE) line else "" }
    }

    internal class FenceReader {
        private var fence: String? = null
        private var fenceDepth = 0

        fun next(line: String): FenceLine {
            val open = fence
            if (open != null) {
                val (depth, content) = unquote(line, fenceDepth)
                val closes = isClosingFence(content, open)
                if (depth < fenceDepth || closes) fence = null
                if (depth >= fenceDepth) return if (closes) FenceLine.MARKER else FenceLine.CONTENT
            }
            val (depth, content) = unquote(line)
            val match = FENCE_OPEN.matchEntire(content)
            // A backtick fence's info string cannot contain backticks (that would be inline code).
            if (match == null || (match.groupValues[1][0] == '`' && '`' in match.groupValues[2])) return FenceLine.OUTSIDE
            fence = match.groupValues[1]
            fenceDepth = depth
            return FenceLine.MARKER
        }
    }

    internal fun isAtxHeading(line: String): Boolean {
        var at = 0
        while (true) at = QUOTE_OR_LIST_MARKER.matchAt(line, at)?.range?.last?.plus(1) ?: break
        return ATX_HEADING.containsMatchIn(line.substring(at))
    }

    /**
     * Inline code spans on one line (opening and closing backtick runs of equal length, as in
     * CommonMark). A run without a matching closer is literal text. The content is trimmed of one
     * leading and trailing space when it has both (CommonMark stripping).
     */
    fun codeSpans(line: String): List<CodeSpan> = spanRanges(line).map { (opener, closer) ->
        val raw = line.substring(opener.last + 1, closer.first)
        val content = if (raw.length >= 2 && raw.startsWith(' ') && raw.endsWith(' ') && raw.isNotBlank()) {
            raw.substring(1, raw.length - 1)
        } else {
            raw
        }
        CodeSpan(content, opener.first)
    }

    /** Blanks inline code spans on one line (see [codeSpans]) with spaces, so their content is not taken as prose. */
    fun stripCodeSpans(line: String): String {
        val chars = line.toCharArray()
        spanRanges(line).forEach { (opener, closer) -> chars.fill(' ', opener.first, closer.last + 1) }
        return String(chars)
    }

    /**
     * Inline links and images on one line, outside code spans (a code span may be the link text),
     * with `<…>` unwrapped. No filtering: absolute URLs and anchors are returned as written.
     */
    fun links(line: String): List<MdLink> =
        INLINE_LINK.findAll(stripCodeSpans(line))
            .map { MdLink(it.groupValues[2].removeSurrounding("<", ">"), it.groups[1]!!.range) }
            .toList()

    /** By index in [lines], whose fences are blanked ([stripFencedBlocks]). */
    internal fun definitions(lines: List<String>): Map<Int, MdDefinition> = buildMap {
        var atBlockStart = true
        var depth = 0
        val comments = commentLines(lines)
        lines.forEachIndexed { i, line ->
            // Unlike other text, a comment also ends the paragraph above it (CommonMark: HTML block).
            if (comments[i]) {
                atBlockStart = true
                return@forEachIndexed
            }
            val (quotes, content) = unquote(line)
            val starts = atBlockStart || quotes > depth
            val definition = if (starts) definition(content) else null
            if (definition != null) put(i, definition)
            atBlockStart = definition != null || content.isBlank() || ATX_HEADING.containsMatchIn(content) || isRule(content) ||
                (!starts && quotes == depth && SETEXT_UNDERLINE.matches(content))
            // Paragraph text with fewer `>` still belongs to the quoted paragraph above it (CommonMark: lazy continuation).
            if (starts || content.isBlank() || quotes > depth) depth = quotes
        }
    }

    private fun definition(content: String): MdDefinition? {
        val (label, target) = DEFINITION.matchEntire(content)?.destructured ?: return null
        // `[^x]: …` is a footnote.
        if (label.isBlank() || label.startsWith('^')) return null
        return MdDefinition(normalizeLabel(label), target.removeSurrounding("<", ">"))
    }

    /** [labels] are normalized ([normalizeLabel]). */
    internal fun references(line: String, labels: Set<String>): List<IntRange> = buildList {
        // Brackets are looked for outside code spans; the label is read from the line as written, code spans included.
        val outside = stripCodeSpans(line)
        var match = REFERENCE.find(outside)
        while (match != null) {
            val text = match.groups[1]!!.range
            val explicit = match.groups[2]?.range
            val label = explicit?.takeIf { it.last > it.first + 1 } ?: text
            val defined = normalizeLabel(line.substring(label.first + 1, label.last)) in labels
            if (defined) add(match.range)
            match = REFERENCE.find(outside, if (defined || explicit == null) match.range.last + 1 else explicit.first)
        }
    }

    internal fun normalizeLabel(label: String): String = label.trim().replace(BLANKS, " ").lowercase()

    private fun isRule(line: String): Boolean {
        if (line.indexOfFirst { it != ' ' } !in 0..3) return false
        val marks = line.filterNot { it == ' ' || it == '\t' }
        return marks.length >= 3 && marks[0] in "*-_" && marks.all { it == marks[0] } && !line.trimStart(' ').startsWith('\t')
    }

    /** By index in [lines], whose fences are blanked ([stripFencedBlocks]); a comment in a quote ends with the quote. */
    private fun commentLines(lines: List<String>): BitSet {
        val comments = BitSet()
        var openAt: Int? = null
        lines.forEachIndexed { i, line ->
            val depth = openAt?.takeIf { unquote(line, it).first == it }
            val (quotes, content) = unquote(line, depth ?: Int.MAX_VALUE)
            val inComment = depth != null || COMMENT_OPEN.containsMatchIn(content)
            if (inComment) comments.set(i)
            openAt = quotes.takeIf { inComment && COMMENT_END !in content }
        }
        return comments
    }

    internal fun level2Headings(markdown: String): List<MdHeading> {
        val lines = stripFencedBlocks(markdown).split('\n')
        val comments = commentLines(lines)
        return lines.mapIndexedNotNull { i, line ->
            val marker = if (comments[i]) null else LEVEL_2_HEADING.find(line)
            marker?.let { MdHeading(i + 1, withoutClosingHashes(line.substring(it.range.last + 1).trim(' ', '\t'))) }
        }
    }

    /** Closing `#`s count only after a blank or as the whole text (CommonMark), so `C#` keeps its `#`. */
    private fun withoutClosingHashes(text: String): String {
        val rest = text.trimEnd('#')
        return if (rest.isEmpty() || rest.last() == ' ' || rest.last() == '\t') rest.trimEnd(' ', '\t') else text
    }

    /** Opener/closer backtick-run ranges of the code spans on one line. */
    private fun spanRanges(line: String): List<Pair<IntRange, IntRange>> = buildList {
        var from = 0
        while (true) {
            val opener = BACKTICK_RUN.find(line, from) ?: break
            var closer = opener.next()
            while (closer != null && closer.value.length != opener.value.length) closer = closer.next()
            if (closer == null) {
                from = opener.range.last + 1
            } else {
                add(opener.range to closer.range)
                from = closer.range.last + 1
            }
        }
    }

    /** Strips up to [maxLevels] block-quote prefixes ([QUOTE_LEVEL]); returns the levels stripped and the rest. */
    private fun unquote(line: String, maxLevels: Int = Int.MAX_VALUE): Pair<Int, String> {
        var depth = 0
        var at = 0
        while (depth < maxLevels) {
            at = QUOTE_LEVEL.matchAt(line, at)?.range?.last?.plus(1) ?: break
            depth++
        }
        return depth to line.substring(at)
    }

    /** Closing fence: up to 3 spaces of indent, then only the opening fence char, at least as many as opened. */
    private fun isClosingFence(line: String, open: String): Boolean {
        val unindented = line.trimStart(' ')
        val marker = unindented.trimEnd()
        return line.length - unindented.length <= 3 && marker.length >= open.length && marker.all { it == open[0] }
    }
}
