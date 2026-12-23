package com.sharpbitstudio.okf

import java.io.File

internal data class BundleFile(val path: String, val file: File)

internal object OkfBundle {
    fun markdownFiles(root: File): List<BundleFile> =
        root.walkTopDown()
            .filter { it.isFile && it.extension == "md" }
            .map { BundleFile(it.relativeTo(root).invariantSeparatorsPath, it) }
            .sortedBy { it.path }
            .toList()
}
