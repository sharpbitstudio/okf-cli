package com.sharpbitstudio.okf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

class OkfVersionDetectionTest {
    @TempDir
    lateinit var dir: File
    private val index get() = dir.resolve("index.md")

    @Test
    fun `version by the text of the root index`() {
        val rows = listOf(
            "---\nokf_version: \"0.3\"\n---\n# Docs\n" to OkfVersion.V0_3,
            "---\nokf_version: '0.3'\n---\n" to OkfVersion.V0_3,
            "---\nokf_version: !!str 0.3\n---\n" to OkfVersion.V0_3,
            "---\ntitle: Docs\nokf_version: \"0.3\"\nx-list: [yes, 010]\n---\n" to OkfVersion.V0_3,
            "\uFEFF---\nokf_version: \"0.3\"\n---\n" to OkfVersion.V0_3,
            "---\r\nokf_version: \"0.3\"\r\n---\r\n# Docs\r\n" to OkfVersion.V0_3,
            "\uFEFF---\r\nokf_version: \"0.3\"\r\n---\r\n" to OkfVersion.V0_3,
            "---\nokf_version: \"0.3\"\nx: !!bool yes\n---\n" to OkfVersion.V0_3,
            "---\nokf_version: \"0.3\"\nx: !!int 1_000\n---\n" to OkfVersion.V0_3,
            "---\nokf_version: \"0.2\"\nx: !!bool yes\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: 0.3\nx: !!bool yes\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: \"0.3\"\nx: !!int y\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: \"0.3\"\nyes: 1\non: 2\n---\n" to OkfVersion.V0_3,
            "---\nokf_version: \"0.2\"\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: 0.3\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: \"0.4\"\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: \"0.3 \"\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: \"0.30\"\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: [\"0.3\"]\n---\n" to OkfVersion.V0_2,
            "---\nokf_version:\n---\n" to OkfVersion.V0_2,
            "---\ntitle: Docs\n---\n" to OkfVersion.V0_2,
            "---\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: \"0.3\"\ntitle: [\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: \"0.3\"\nokf_version: \"0.3\"\n---\n" to OkfVersion.V0_2,
            "---\nokf_version: \"0.3\"\n# Docs\n" to OkfVersion.V0_2,
            "\n---\nokf_version: \"0.3\"\n---\n" to OkfVersion.V0_2,
            "# Docs\n\nokf_version: \"0.3\"\n" to OkfVersion.V0_2,
            "" to OkfVersion.V0_2,
        )
        assertAll(
            rows.map { (text, expected) ->
                {
                    index.writeText(text)
                    assertEquals(expected, OkfBundle.version(dir), text)
                }
            },
        )
    }

    @Test
    fun `only a file named exactly index md declares a version`() {
        assertEquals(OkfVersion.V0_2, OkfBundle.version(dir.resolve("gone")))
        assertEquals(OkfVersion.V0_2, OkfBundle.version(dir))
        dir.resolve("INDEX.md").writeText(ROOT_INDEX)
        assertEquals(OkfVersion.V0_2, OkfBundle.version(dir))
        assertEquals(OkfVersion.V0_2, OkfBundle.version(dir.resolve("INDEX.md")))
        dir.resolve("INDEX.md").delete()
        index.mkdirs()
        index.resolve("index.md").writeText(ROOT_INDEX)
        assertEquals(OkfVersion.V0_2, OkfBundle.version(dir))
    }

    @Test
    fun `root that cannot be listed still declares its version`() {
        val root = dir.resolve("docs").apply { mkdirs() }
        root.resolve("index.md").writeText(ROOT_INDEX)
        try {
            root.setReadable(false)
            assumeTrue(root.list() == null, "the directory can be listed")
            assertEquals(OkfVersion.V0_3, OkfBundle.version(root))
            assertEquals(OkfVersion.V0_2, OkfBundle.version(root.resolve("index.md")))
        } finally {
            root.setReadable(true)
        }
    }

    @Test
    fun `linked root index is read through the link`() {
        val target = dir.resolve("outside/root.txt").apply { parentFile.mkdirs() }.apply { writeText(ROOT_INDEX) }
        symbolicLink(index, target)
        assertEquals(OkfVersion.V0_3, OkfBundle.version(dir))
        target.delete()
        assertEquals(OkfVersion.V0_2, OkfBundle.version(dir))
    }

    @Test
    fun `root index that cannot be read declares no version`() {
        index.writeText(ROOT_INDEX)
        RandomAccessFile(index, "rw").use { file ->
            // Windows refuses to read a locked region; elsewhere the lock is advisory and the permission counts.
            file.channel.lock().use {
                index.setReadable(false)
                assumeTrue(runCatching { index.readText() }.exceptionOrNull() is IOException, "the file can be read")
                assertEquals(OkfVersion.V0_2, OkfBundle.version(dir))
            }
        }
    }

    @Test
    fun `federated repository has the version its bundle declares`() {
        val config = TestConfigs.SR
        dir.resolve("docs").mkdirs()
        for (version in OkfVersion.entries) {
            dir.resolve("docs/index.md").writeText("---\nokf_version: \"${version.value}\"\n---\n")
            assertEquals(version, FederatedRepo(dir, config).version)
        }
    }

    @Test
    fun `check requires a reference checker of its own version`() {
        fun refs(version: OkfVersion) = OkfRefChecker(RepoIndex(emptyList()), "docs", version = version)
        fun check(declared: OkfVersion, refs: OkfVersion): OkfCheckResult {
            index.writeText("---\nokf_version: \"${declared.value}\"\n---\n")
            return OkfChecker.check(dir, TestConfigs.SR, strict = true, refs = refs(refs))
        }
        for (version in OkfVersion.entries) assertEquals(emptyList<String>(), check(version, version).problems)
        for ((declared, refs) in listOf(OkfVersion.V0_3 to OkfVersion.V0_2, OkfVersion.V0_2 to OkfVersion.V0_3)) {
            val e = assertThrows<IllegalArgumentException> { check(declared, refs) }
            assertEquals("refs reads references by OKF ${refs.value}, the bundle is checked by OKF ${declared.value}", e.message)
        }
    }

    private companion object {
        const val ROOT_INDEX = "---\nokf_version: \"0.3\"\n---\n# Docs\n"
    }
}
