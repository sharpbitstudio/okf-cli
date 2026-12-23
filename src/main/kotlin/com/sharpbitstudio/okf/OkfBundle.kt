package com.sharpbitstudio.okf

import java.io.File

internal data class BundleFile(val path: String, val file: File)

internal object OkfBundle {
    val HTTP_SCHEME = Regex("^https?:", RegexOption.IGNORE_CASE)

    fun markdownFiles(root: File): List<BundleFile> =
        root.walkTopDown()
            .filter { it.isFile && it.extension == "md" }
            .map { BundleFile(it.relativeTo(root).invariantSeparatorsPath, it) }
            .sortedBy { it.path }
            .toList()

    fun resolve(target: String, from: String): String? {
        if ('#' in target || '?' in target || target.contains("%2F", ignoreCase = true) || HTTP_SCHEME.containsMatchIn(target)) return null
        val decoded = OkfRefChecker.percentDecode(target) ?: return null
        if ('\\' in decoded || decoded.any(Char::isISOControl)) return null
        val path = decoded.removePrefix("/")
        if (OkfCodePaths.WINDOWS_DRIVE.containsMatchIn(path) || path.split('/').any(String::isEmpty)) return null
        return OkfRefChecker.normalize(if (decoded.startsWith('/')) path else "${from.substringBeforeLast('/', "")}/$path")
    }
}
