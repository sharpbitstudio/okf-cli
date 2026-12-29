package com.sharpbitstudio.okf.cli

import org.junit.jupiter.api.Assumptions.assumeFalse
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.time.Instant

/** A throwaway git repository [repo] with settings of its own in [home], and [OkfCli] runs in it. */
internal class CliRepo(private val home: File, val repo: File) {
    /** [out] is raw, with CR LF where the tool used `println`; [err] has LF only. */
    data class Run(val code: Int, val out: String, val err: String)

    init {
        val empty = home.resolve("empty").apply { writeText("") }
        git("init", "-q", "-b", "main")
        listOf(
            "user.name" to "t",
            "user.email" to "t@t",
            "commit.gpgsign" to "false",
            "core.autocrlf" to "false",
            "core.fsmonitor" to "false",
            "core.hooksPath" to home.resolve("no-hooks").path,
            // The tool's own git calls inherit the global config: keep ignore rules and attributes (filters) repo-only.
            "core.excludesFile" to empty.path,
            "core.attributesFile" to empty.path,
        ).forEach { (key, value) -> git("config", key, value) }
    }

    fun write(path: String, text: String) {
        repo.resolve(path).apply { parentFile.mkdirs() }.writeText(text)
    }

    fun commit(message: String) {
        git("add", "-A")
        git("commit", "-q", "-m", message)
    }

    fun git(vararg args: String): String {
        val process = ProcessBuilder(listOf("git") + args).directory(repo).redirectErrorStream(true)
            .apply {
                environment()["GIT_CONFIG_GLOBAL"] = home.resolve("empty").path
                environment()["GIT_CONFIG_NOSYSTEM"] = "1"
            }
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.joinToString(" ")} failed: $output" }
        return output.trim()
    }

    fun submodule(path: String) {
        write("$path/README.md", "inner\n")
        git("-C", path, "init", "-q")
        git("-C", path, "add", "README.md")
        git("-C", path, "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false", "commit", "-q", "-m", "inner")
    }

    fun <T> withUnreadable(path: String, block: () -> T): T {
        val file = repo.resolve(path)
        // On Windows a lock keeps every other handle from reading, those of this process too.
        if (WINDOWS) return FileChannel.open(file.toPath(), StandardOpenOption.WRITE).use { channel -> channel.lock().use { block() } }
        file.setReadable(false, false)
        try {
            assumeFalse(file.canRead(), "running as root")
            return block()
        } finally {
            file.setReadable(true, false)
        }
    }

    fun run(vararg args: String, githubActions: Boolean = false): Run = runIn(repo, *args, "--repo=${repo.path}", githubActions = githubActions)

    fun runIn(cwd: File, vararg args: String, githubActions: Boolean = false): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val now = Instant.parse("2026-09-25T00:00:00Z")
        val code = OkfCli(CrLfPrintStream(out), CrLfPrintStream(err), githubActions, now = { now }).run(args.toList(), cwd)
        return Run(code, out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8).replace("\r\n", "\n"))
    }

    private class CrLfPrintStream(out: ByteArrayOutputStream) : PrintStream(out, true, Charsets.UTF_8) {
        override fun println() = print("\r\n")

        override fun println(x: String?) = print("$x\r\n")

        override fun println(x: Any?) = print("$x\r\n")
    }

    companion object {
        val WINDOWS = System.getProperty("os.name").startsWith("Windows")

        fun junction(link: File, target: File) {
            val process = ProcessBuilder("cmd", "/c", "mklink", "/J", link.path, target.path).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor() == 0) { output }
        }

        fun rootIndex(version: String = "0.3") = "---\nokf_version: \"$version\"\n---\n# Docs\n"

        fun guide(glob: String, extra: String = "", type: String = "Guide") =
            "---\ntype: $type\ntitle: T\ndescription: D\n${extra}code_paths: [\"$glob\"]\n---\n# Guide\n\ntext\n"
    }
}
