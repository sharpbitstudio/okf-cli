package com.sharpbitstudio.okf

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Skips the test where the system cannot create links, but fails it on GitHub Actions. */
internal fun symbolicLink(link: File, target: File) {
    link.parentFile.mkdirs()
    try {
        Files.createSymbolicLink(link.toPath(), target.toPath())
    } catch (e: IOException) {
        if (System.getenv("GITHUB_ACTIONS") == "true") throw e
        assumeTrue(false, "no symbolic links on this system: ${e.message}")
    }
}
