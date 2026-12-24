package com.sharpbitstudio.okf

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException

internal data class BundleFile(val path: String, val file: File)

internal object OkfBundle {
    val HTTP_SCHEME = Regex("^https?:", RegexOption.IGNORE_CASE)

    // `File.isFile` alone accepts `INDEX.md` on Windows and macOS; an unlistable root may still hold the file.
    fun version(root: File): OkfVersion {
        if (root.list()?.contains("index.md") == false) return OkfVersion.V0_2
        val index = root.resolve("index.md").takeIf(File::isFile) ?: return OkfVersion.V0_2
        val text = try {
            index.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            return OkfVersion.V0_2
        }
        // The 0.2 reader too: else a value that only 0.3 rejects would be reported as an unsupported version.
        val fm = listOf(OkfVersion.V0_3, OkfVersion.V0_2).firstNotNullOfOrNull { OkfFrontmatter.parse(text, it) as? Frontmatter.Present }
        return if (fm?.data?.get("okf_version") == OkfVersion.V0_3.value) OkfVersion.V0_3 else OkfVersion.V0_2
    }

    fun markdownFiles(root: File, version: OkfVersion = OkfVersion.V0_2): List<BundleFile> =
        root.walkTopDown()
            .onEnter { it == root || includes(it, version) }
            .filter { it.extension == "md" && includes(it, version) && it.isFile }
            .map { BundleFile(it.relativeTo(root).invariantSeparatorsPath, it) }
            .sortedBy { it.path }
            .toList()

    /** For an [entry] below the bundle root: the root itself may be a symbolic link or start with a dot. */
    fun includes(entry: File, version: OkfVersion): Boolean =
        version < OkfVersion.V0_3 || (!entry.name.startsWith(".") && !isSymbolicLink(entry))

    fun hasDirectory(root: File, name: String, version: OkfVersion): Boolean =
        root.resolve(name).let { includes(it, version) && it.isDirectory }

    /** Writing one of these would change the file the link points to. */
    fun linkedIndexes(root: File, version: OkfVersion): List<String> {
        if (version < OkfVersion.V0_3) return emptyList()
        val generated = listOf(OkfIndexRenderer.ADR_DIR, OkfIndexRenderer.FEATURES_DIR).filter { hasDirectory(root, it, version) }
        return (listOf("index.md") + generated.map { "$it/index.md" }).filter { isSymbolicLink(root.resolve(it)) }
    }

    private fun isSymbolicLink(file: File): Boolean =
        try {
            Files.isSymbolicLink(file.toPath())
        } catch (_: InvalidPathException) {
            false // A name the locale cannot encode; `File` does not find such a file either.
        }

    fun linkedIndexProblem(path: String) = "$path is a symbolic link — replace it with a regular file"

    fun requireNoLinkedIndex(root: File, version: OkfVersion) {
        linkedIndexes(root, version).firstOrNull()?.let { throw OkfException(linkedIndexProblem(it)) }
    }

    fun resolve(target: String, from: String): String? {
        if ('#' in target || '?' in target || target.contains("%2F", ignoreCase = true) || HTTP_SCHEME.containsMatchIn(target)) return null
        val decoded = OkfRefChecker.percentDecode(target) ?: return null
        if ('\\' in decoded || decoded.any(Char::isISOControl)) return null
        val path = decoded.removePrefix("/")
        val segments = path.split('/')
        if (OkfCodePaths.WINDOWS_DRIVE.containsMatchIn(path) || segments.any(String::isEmpty) || segments.last() in setOf(".", "..")) return null
        return OkfRefChecker.normalize(if (decoded.startsWith('/')) path else "${from.substringBeforeLast('/', "")}/$path")
    }
}
