package com.sharpbitstudio.okf.cli

import com.sharpbitstudio.okf.OkfConfigException
import com.sharpbitstudio.okf.OkfRefChecker.Companion.printable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

internal class RepoPaths(repo: File) {
    enum class Kind { MISSING, DIRECTORY, OTHER }

    private val root = repo.toPath().normalize()
    private val realRoot by lazy { real(root) }

    /** Repo-relative and `/`-separated; empty for the repo root. */
    fun relative(argument: String): String {
        if (argument.isEmpty()) throw OkfConfigException("a path must not be empty")
        val shown = "'${printable(argument)}'"
        val pattern = "$shown is a pattern; pass files or directories"
        val outside = "$shown is outside the repository"
        val path = try {
            Path.of(argument).normalize()
        } catch (_: InvalidPathException) {
            // The `?` of `\\?\C:\a`, which not every Java version parses, is no pattern.
            throw OkfConfigException(if (isPattern(argument.removePrefix("\\\\?\\"))) pattern else "$shown is not a valid path")
        }
        // A look at a UNC path can wait for the network, or send credentials to its host.
        if (isUnc(path) && path.root != root.root && path.root != realRoot?.root) throw OkfConfigException(outside)
        val names = when {
            path.isAbsolute -> belowRealRoot(path)
            path.root != null -> null // Drive-relative (`C:a`) or `\a` on Windows.
            else -> belowRoot(root.resolve(path).normalize())
        }?.map(Path::toString)
        val below = names?.joinToString("/")
        if (isPattern(below ?: path.toString()) && (below == null || kind(below) == Kind.MISSING)) throw OkfConfigException(pattern)
        return below ?: throw OkfConfigException(outside)
    }

    fun kind(relative: String): Kind {
        if (relative.isEmpty()) return Kind.DIRECTORY
        val names = relative.split('/')
        var path = root
        names.forEachIndexed { index, name ->
            // Windows and macOS also find a name in another case, which git and `code_paths` tell apart.
            if (path.toFile().list()?.contains(name) == false) return Kind.MISSING
            path = path.resolve(name)
            val attributes = try {
                Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (_: IOException) {
                return Kind.MISSING
            }
            // A Windows junction is both a directory and `isOther`.
            if (!attributes.isDirectory || attributes.isOther) return if (index == names.lastIndex) Kind.OTHER else Kind.MISSING
        }
        return Kind.DIRECTORY
    }

    private fun isPattern(path: String) = path.any { it == '*' || it == '?' }

    private fun isUnc(path: Path) = path.root?.toString().orEmpty().startsWith("\\\\")

    private fun belowRoot(path: Path): List<Path>? = if (path.startsWith(root)) path.drop(root.nameCount) else null

    // From the top down: a link inside the repo that points back to its root must not be taken for the root.
    private fun belowRealRoot(path: Path): List<Path>? {
        val depth = (0..path.nameCount).firstOrNull { depth ->
            val prefix = if (depth == 0) path.root else path.root.resolve(path.subpath(0, depth))
            real(prefix)?.let { it == realRoot } == true
        }
        return depth?.let { path.drop(it) }
    }

    // Not `canonicalFile`: on Windows it follows links only on newer Java versions.
    private fun real(path: Path): Path? =
        try {
            path.toRealPath()
        } catch (_: IOException) {
            null
        }
}
