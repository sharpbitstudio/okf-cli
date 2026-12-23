package com.sharpbitstudio.okf

import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.nodes.Tag
import org.yaml.snakeyaml.representer.Representer
import org.yaml.snakeyaml.resolver.Resolver
import java.io.File
import java.util.regex.Pattern

/**
 * Thrown when bundle content cannot be turned into an index (e.g. broken frontmatter), git cannot
 * run, or `okf.yaml` is invalid ([OkfConfigException]).
 */
open class OkfException(message: String) : RuntimeException(message)

/** Result of reading the YAML frontmatter block of one Markdown file. */
sealed interface Frontmatter {
    /** File has no `---` line before its first content — not (yet) migrated to OKF. */
    data object Absent : Frontmatter

    data class Invalid(val reason: String) : Frontmatter

    data class Present(val data: Map<String, Any?>) : Frontmatter {
        fun string(key: String): String? = data[key]?.toString()?.trim()?.takeIf { it.isNotEmpty() }

        fun tags(version: OkfVersion = OkfVersion.V0_2): List<String> =
            when (val raw = data["tags"]) {
                null -> emptyList()
                is List<*> -> raw.mapNotNull { it?.toString()?.trim() }
                else -> (if (version < OkfVersion.V0_3) raw.toString().split(',') else listOf(raw.toString())).map { it.trim() }
            }.filter { it.isNotEmpty() }
    }
}

object OkfFrontmatter {
    /** The built-in `type` taxonomy; a repo adds names without rules of their own through `extra_types` ([OkfConfig]). */
    val TYPES = setOf("ADR", "Feature Record", "Plan", "Guide", "Risk Register", "Convention", "Product Spec", "Satellite Note")

    /** Reserved OKF file names — never carry document frontmatter (except the bundle-root index.md). */
    val RESERVED = setOf("index.md", "log.md")

    private const val BOM = "\uFEFF"

    private val ABSENT_WHEN_EMPTY = setOf("status", "stale_after", "superseded_by", "tags")

    fun read(file: File, version: OkfVersion = OkfVersion.V0_2): Frontmatter = parse(file.readText(Charsets.UTF_8), version)

    /** Strips a UTF-8 BOM and converts CRLF to LF, so CRLF checkouts (core.autocrlf) compare equal. */
    fun normalize(text: String): String = text.removePrefix(BOM).replace("\r\n", "\n")

    /** Markdown body after the closing `---` of the frontmatter (the whole text when there is none), LF-normalized. */
    fun body(text: String): String {
        val lines = normalize(text).split('\n')
        return lines.drop(bodyStart(lines)).joinToString("\n")
    }

    internal fun bodyStart(lines: List<String>): Int {
        if (lines.first().trimEnd() != "---") return 0
        val close = (1 until lines.size).firstOrNull { lines[it].trimEnd() == "---" } ?: return lines.size
        return close + 1
    }

    fun parse(text: String, version: OkfVersion = OkfVersion.V0_2): Frontmatter {
        val lines = normalize(text).split('\n')
        if (lines.first().trimEnd() != "---") {
            // A `---` as the first non-blank line is clearly intended frontmatter, just misplaced.
            val misplaced = lines.firstOrNull { it.isNotBlank() }?.trimEnd() == "---"
            return if (misplaced) {
                Frontmatter.Invalid("frontmatter must start on line 1 (found `---` after blank line(s))")
            } else {
                Frontmatter.Absent
            }
        }
        val close = (1 until lines.size).firstOrNull { lines[it].trimEnd() == "---" }
            ?: return Frontmatter.Invalid("frontmatter opened with '---' on line 1 but never closed")
        val yamlText = lines.subList(1, close).joinToString("\n")
        val loaded = try {
            yaml(version).load<Any?>(yamlText)
        } catch (e: YAMLException) {
            return Frontmatter.Invalid("frontmatter YAML does not parse: ${parseError(e).replace(Regex("\\s+"), " ")}")
        }
        return when (loaded) {
            null -> Frontmatter.Present(emptyMap())
            is Map<*, *> -> {
                val data = loaded.entries.associate { (k, v) -> k.toString() to v }
                Frontmatter.Present(if (version < OkfVersion.V0_3) data else data.filterNot { (k, v) -> k in ABSENT_WHEN_EMPTY && isEmpty(v) })
            }
            else -> {
                val kind = if (loaded is YamlNumber) "Number" else loaded::class.simpleName
                Frontmatter.Invalid("frontmatter must be a YAML mapping, got $kind")
            }
        }
    }

    private fun isEmpty(value: Any?) = value == null || (value is String && value.isBlank()) || (value is List<*> && value.isEmpty())

    /**
     * A construction error wrapped by [yaml] (`isWrappedToRootException`) carries `cause.toString()` as its
     * message — the Java class name; report the cause's own message instead.
     */
    private fun parseError(e: YAMLException): String {
        val cause = e.cause
        return if (cause != null && e.message == cause.toString()) {
            "value does not match its explicit tag (${cause.message ?: cause::class.simpleName})"
        } else {
            e.message.orEmpty()
        }
    }

    // Yaml instances are not thread-safe — build one per parse. Duplicate keys are rejected
    // (DuplicateKeyException is a YAMLException, so it surfaces as Frontmatter.Invalid). A value that does
    // not fit its explicit tag (`!!int bogus` → NumberFormatException) is wrapped into a YAMLException too.
    private fun yaml(version: OkfVersion): Yaml {
        val loaderOptions = LoaderOptions().apply {
            isAllowDuplicateKeys = false
            isWrappedToRootException = true
        }
        val dumperOptions = DumperOptions()
        val representer = Representer(dumperOptions)
        return when (version) {
            OkfVersion.V0_2 -> Yaml(SafeConstructor(loaderOptions), representer, dumperOptions, loaderOptions, NoTimestampResolver())
            OkfVersion.V0_3 -> Yaml(CoreSchemaConstructor(loaderOptions), representer, dumperOptions, loaderOptions, CoreSchemaResolver())
        }
    }

    /**
     * Keeps dates/timestamps as the literal strings the author wrote (no java.util.Date
     * coercion), so format checks (`adr_date` = YYYY-MM-DD, ISO-8601 `at`) see the raw value.
     */
    internal class NoTimestampResolver : Resolver() {
        override fun addImplicitResolver(tag: Tag, regexp: Pattern, first: String?, limit: Int) {
            if (tag != Tag.TIMESTAMP) super.addImplicitResolver(tag, regexp, first, limit)
        }
    }
}
