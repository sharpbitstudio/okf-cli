package com.sharpbitstudio.okf

import java.io.File
import java.nio.file.Files
import java.nio.file.InvalidPathException

internal data class BundleFile(val path: String, val file: File)

internal object OkfBundle {
    val HTTP_SCHEME = Regex("^https?:", RegexOption.IGNORE_CASE)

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
        if (OkfCodePaths.WINDOWS_DRIVE.containsMatchIn(path) || path.split('/').any(String::isEmpty)) return null
        return OkfRefChecker.normalize(if (decoded.startsWith('/')) path else "${from.substringBeforeLast('/', "")}/$path")
    }
}
