package com.agentreader.mobile.desktop

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The choice of library directory has to outlive the library it points at, so it is stored outside
 * it. These tests pin the two things that matter: a choice round-trips, and clearing it really
 * clears it (「恢复默认」must not leave a stale path behind).
 */
class HostConfigTest {

    private val base: Path = Files.createTempDirectory("ar-host-config")
    private val data: Path = base.resolve("userData")
    private val home: Path = base.resolve("home")
    private val temp: Path = base.resolve("tmp")

    @AfterTest
    fun cleanup() {
        runCatching {
            Files.walk(base).use { paths ->
                paths.forEach { runCatching { it.toFile().setWritable(true) } }
            }
        }
        base.toFile().deleteRecursively()
    }

    private fun candidates(): List<Path> = HostConfig.candidates(data = data, home = home, temp = temp)

    private fun write(dataDir: Path?): Boolean = HostConfig.write(dataDir, candidates())

    private fun read(): Path? = HostConfig.read(candidates())

    @Test
    fun theFirstCandidateSitsBesideTheSharedUserDataAndTheOthersAreFallbacks() {
        val list = candidates()
        assertEquals(3, list.size)
        assertEquals(data.resolve("host.properties"), list[0])
        assertEquals(home.resolve(".agentreader").resolve("host.properties"), list[1])
        assertEquals(temp.resolve("agentreader-host.properties"), list[2])
    }

    @Test
    fun aChoiceRoundTrips() {
        val chosen = base.resolve("books-on-an-external-drive")
        Files.createDirectories(chosen)

        write(chosen)
        assertEquals(
            chosen.toAbsolutePath().normalize(),
            read(),
            "the stored path comes back absolute",
        )
    }

    @Test
    fun clearingTheChoiceRemovesIt() {
        val chosen = base.resolve("temporary-choice")
        Files.createDirectories(chosen)
        write(chosen)
        assertNotNull(read())

        write(null)

        assertNull(read(), "恢复默认 must forget the stored path, not leave it behind")
    }

    @Test
    fun theChoiceSurvivesAnUnwritableLibraryDirectory() {
        // The whole point: userData is read-only, yet the preference still gets stored elsewhere.
        Files.createDirectories(data)
        runCatching { Files.setPosixFilePermissions(data, PosixFilePermissions.fromString("r-xr-xr-x")) }
        check(!isWritableDirectory(data)) { "could not make the userData directory read-only" }

        val chosen = base.resolve("somewhere-writable")
        Files.createDirectories(chosen)
        write(chosen)

        // Written to the next candidate (home/.agentreader) rather than the read-only first one.
        assertFalse(Files.exists(data.resolve("host.properties")))
        assertTrue(Files.exists(home.resolve(".agentreader").resolve("host.properties")))
        assertEquals(chosen.toAbsolutePath().normalize(), read())
    }
}
