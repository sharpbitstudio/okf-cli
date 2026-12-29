package com.sharpbitstudio.okf.cli

import com.sharpbitstudio.okf.OkfConfigException
import com.sharpbitstudio.okf.cli.CliRepo.Companion.junction
import com.sharpbitstudio.okf.symbolicLink
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class RepoPathsTest {
    @TempDir
    lateinit var parent: File

    private val repo by lazy { parent.resolve("repo").apply { mkdirs() } }

    @Test
    fun `a relative path is resolved lexically from the root`() {
        mapOf(
            "src/A.kt" to "src/A.kt",
            "./src//A.kt" to "src/A.kt",
            "src/x/../A.kt" to "src/A.kt",
            "src/" to "src",
            "." to "",
            "./" to "",
            "src/.." to "",
            "../repo/src" to "src",
            "../repo" to "",
            "./-name" to "-name",
            "a b/č.kt" to "a b/č.kt",
        ).forEach { (argument, expected) -> assertEquals(expected, relative(argument), argument) }
    }

    @Test
    fun `a relative path that leaves the root is outside`() {
        listOf("..", "../", "../other", "src/../../repo2/A.kt", "../../x").forEach { assertError("'$it' is outside the repository", it) }
    }

    @Test
    fun `an absolute path is accepted at or below the root`() {
        val root = repo.absolutePath
        assertEquals("", relative(root))
        assertEquals("", relative("$root/src/.."))
        assertEquals("src/A.kt", relative("$root/src/./A.kt"))
        assertEquals("src/A.kt", relative("$root/../repo/src/A.kt"))
        listOf(parent.absolutePath, "$root/..", "${root}2/A.kt", "$root/../other").forEach { assertError("'$it' is outside the repository", it) }
    }

    @Test
    fun `an absolute path through a link to the root is accepted, one through a link into the repository is not`() {
        repo.resolve("src").mkdirs()
        val toRoot = parent.resolve("toRoot")
        val toSrc = parent.resolve("toSrc")
        symbolicLink(toRoot, repo)
        symbolicLink(toSrc, repo.resolve("src"))
        assertEquals("src/A.kt", relative("${toRoot.absolutePath}/src/A.kt"))
        assertEquals("src/A.kt", RepoPaths(toRoot).relative("${repo.absolutePath}/src/A.kt"))
        val into = "${toSrc.absolutePath}/A.kt"
        assertError("'$into' is outside the repository", into)
    }

    @Test
    fun `links inside the repository are not followed`() {
        symbolicLink(repo.resolve("self"), repo)
        symbolicLink(repo.resolve("up"), parent)
        assertEquals("self/A.kt", relative("${repo.absolutePath}/self/A.kt"))
        assertEquals("up/A.kt", relative("up/A.kt"))
        assertEquals("up/repo/A.kt", relative("${repo.absolutePath}/up/repo/A.kt"))
    }

    @Test
    fun `an empty argument and a pattern are errors`() {
        assertError("a path must not be empty", "")
        listOf("*", "src/*.kt", "a?", "${repo.absolutePath}/*", "../*").forEach { assertError("'$it' is a pattern; pass files or directories", it) }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun `an existing file with a pattern character, and a backslash in a name`() {
        repo.resolve("a*b?").writeText("x")
        assertEquals("a*b?", relative("a*b?"))
        assertEquals("a*b?", relative("${repo.absolutePath}/a*b?"))
        assertEquals("a\\b", relative("a\\b"))
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun `a pattern character is looked at after the path is resolved`() {
        repo.resolve("src").mkdirs()
        repo.resolve("src/a*b.kt").writeText("x")
        assertEquals("src/a*b.kt", relative("src/missing/../a*b.kt"))
        assertEquals("src/a*b.kt", relative("${repo.absolutePath}/missing/../src/a*b.kt"))
        assertEquals("src/A.kt", relative("s*/../src/A.kt"))
        assertError("'src/a*b.kt/x' is a pattern; pass files or directories", "src/a*b.kt/x")
    }

    @Test
    fun `a path the system cannot parse is an error`() {
        assertError("'a\\u0000b' is not a valid path", "a\u0000b")
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `Windows paths`() {
        val root = repo.absolutePath
        assertEquals("src/A.kt", relative(".\\src\\A.kt"))
        assertEquals("src/A.kt", relative("$root\\src\\A.kt"))
        assertEquals("src/A.kt", relative("${root.replace('\\', '/')}/src/A.kt"))
        assertEquals("src/A.kt", relative("${root.lowercase()}\\src\\A.kt"))
        assertEquals("src/A.kt", relative("${root.uppercase()}\\src\\A.kt"))
        listOf("/src/A.kt", "\\src\\A.kt", "${root.take(2)}src", "Q:\\src").forEach { assertError("'$it' is outside the repository", it) }
        listOf("a|b", "src/A.kt ", "a:b:c").forEach { assertError("'$it' is not a valid path", it) }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `a junction to the root is accepted, one inside the repository is not followed`() {
        repo.resolve("src").mkdirs()
        junction(parent.resolve("toRoot"), repo)
        junction(parent.resolve("toSrc"), repo.resolve("src"))
        junction(repo.resolve("self"), repo)
        assertEquals("src/A.kt", relative("${parent.absolutePath}\\toRoot\\src\\A.kt"))
        assertEquals("src/A.kt", RepoPaths(parent.resolve("toRoot")).relative("${repo.absolutePath}\\src\\A.kt"))
        assertEquals("self/A.kt", relative("${repo.absolutePath}\\self\\A.kt"))
        val into = "${parent.absolutePath}\\toSrc\\A.kt"
        assertError("'$into' is outside the repository", into)
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `UNC paths, and the long form of a drive path where Java reads it`() {
        assertError("'\\\\server.invalid\\share\\A.kt' is outside the repository", "\\\\server.invalid\\share\\A.kt")
        val long = "\\\\?\\${repo.absolutePath}\\src\\A.kt"
        if (runCatching { Path.of(long) }.isSuccess) {
            assertEquals("src/A.kt", relative(long))
        } else {
            assertError("'$long' is not a valid path", long)
        }
    }

    private fun relative(argument: String) = RepoPaths(repo).relative(argument)

    private fun assertError(message: String, argument: String) =
        assertEquals(message, assertThrows<OkfConfigException> { relative(argument) }.message, argument)
}
