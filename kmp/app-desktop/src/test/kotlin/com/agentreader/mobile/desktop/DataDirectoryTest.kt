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
 * The library has to land somewhere writable. A machine whose shared `{userData}` is read-only (a
 * locked volume, a sandboxed shell, Managed Macs) must still get a shelf it can save into, and an
 * explicit `AGENTREADER_DATA_DIR` must never be second-guessed.
 */
class DataDirectoryTest {

    private val root: Path = Files.createTempDirectory("ar-data-dir")
    private val primary: Path = root.resolve("primary")
    private val runtimeLocal: Path = root.resolve("cwd/.run-data")
    private val temp: Path = root.resolve("tmp/agentreader-data")

    @AfterTest
    fun cleanup() {
        // Restore permissions so recursive delete works.
        runCatching {
            Files.walk(root).use { paths ->
                paths.forEach { runCatching { it.toFile().setWritable(true) } }
            }
        }
        root.toFile().deleteRecursively()
    }

    private fun choose() = chooseDataDirectory(
        explicit = null,
        primary = primary,
        runtimeLocal = runtimeLocal,
        temp = temp,
    )

    private fun seedLibrary(dir: Path, ids: List<String>) {
        for (id in ids) {
            val docDir = dir.resolve("library").resolve(id)
            Files.createDirectories(docDir)
            Files.writeString(docDir.resolve("doc.json"), """{"id":"$id"}""")
        }
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("settings.json"), """{"readerLayout":"spread"}""")
    }

    @Test
    fun theSharedUserDataDirectoryWinsWhenItIsWritable() {
        seedLibrary(primary, listOf("doc-a"))
        val choice = choose()
        assertEquals(primary, choice.path)
        assertNull(choice.notice, "no banner when the usual directory works")
    }

    @Test
    fun aReadOnlyPrimaryFallsBackToTheRuntimeDirectoryAndCopiesTheBooks() {
        seedLibrary(primary, listOf("doc-a", "doc-b"))
        makeReadOnly(primary)

        val choice = choose()

        assertEquals(runtimeLocal, choice.path, "should use .run-data next to the app")
        val notice = assertNotNull(choice.notice)
        assertTrue(notice.contains(runtimeLocal.toString()), notice)
        assertTrue(notice.contains("已复制"), notice)
        assertTrue(Files.isRegularFile(runtimeLocal.resolve("library/doc-a/doc.json")))
        assertTrue(Files.isRegularFile(runtimeLocal.resolve("library/doc-b/doc.json")))
        assertEquals(
            """{"readerLayout":"spread"}""",
            Files.readString(runtimeLocal.resolve("settings.json")),
            "the reading preferences come along, so the shelf looks the same",
        )
        // The original library is untouched.
        assertTrue(Files.isRegularFile(primary.resolve("library/doc-a/doc.json")))
    }

    @Test
    fun anExistingRuntimeLibraryIsNeverOverwritten() {
        seedLibrary(primary, listOf("doc-a"))
        seedLibrary(runtimeLocal, listOf("only-here"))
        makeReadOnly(primary)

        val choice = choose()

        assertEquals(runtimeLocal, choice.path)
        assertTrue(Files.isRegularFile(runtimeLocal.resolve("library/only-here/doc.json")))
        assertFalse(
            Files.exists(runtimeLocal.resolve("library/doc-a")),
            "seeding must not merge into a shelf the user already has there",
        )
        assertTrue(assertNotNull(choice.notice).contains("还没有书库"), choice.notice.orEmpty())
    }

    @Test
    fun theTempDirectoryIsTheLastResortWhenTheWorkingDirectoryIsAlsoReadOnly() {
        seedLibrary(primary, listOf("doc-a"))
        makeReadOnly(primary)
        Files.createDirectories(runtimeLocal.parent!!)
        makeReadOnly(runtimeLocal.parent!!)

        val choice = choose()

        assertEquals(temp, choice.path)
        assertNotNull(choice.notice)
    }

    @Test
    fun nothingWritableKeepsTheDefaultAndExplainsWhy() {
        makeReadOnly(primary)
        Files.createDirectories(runtimeLocal.parent!!)
        makeReadOnly(runtimeLocal.parent!!)
        // Point the temp candidate at an uncreatable location.
        val unusable = chooseDataDirectory(
            explicit = null,
            primary = primary,
            runtimeLocal = runtimeLocal,
            temp = primary.resolve("nested/temp"),
        )
        assertEquals(primary, unusable.path)
        assertTrue(assertNotNull(unusable.notice).contains("不可写"), unusable.notice.orEmpty())
    }

    @Test
    fun aStoredChoiceIsUsedAsIs() {
        seedLibrary(primary, listOf("from-default"))
        val chosen = root.resolve("chosen")
        seedLibrary(chosen, listOf("from-chosen"))

        val choice = chooseDataDirectory(
            explicit = null,
            chosen = chosen,
            primary = primary,
            runtimeLocal = runtimeLocal,
            temp = temp,
        )

        assertEquals(chosen, choice.path)
        assertNull(choice.notice, "picking a directory by hand is normal operation")
    }

    @Test
    fun aStoredChoiceThatStoppedWorkingFallsBackToTheDefaultAndSaysSo() {
        seedLibrary(primary, listOf("from-default"))
        val chosen = root.resolve("unplugged")
        Files.createDirectories(chosen)
        makeReadOnly(chosen)

        val choice = chooseDataDirectory(
            explicit = null,
            chosen = chosen,
            primary = primary,
            runtimeLocal = runtimeLocal,
            temp = temp,
        )

        assertEquals(primary, choice.path, "the shared userData beats a fresh local copy")
        val notice = assertNotNull(choice.notice)
        assertTrue(notice.contains(chosen.toString()), notice)
        assertTrue(notice.contains(primary.toString()), notice)
    }

    @Test
    fun anUnusableChoiceAndDefaultCopyTheChosenLibraryToTheFallback() {
        val chosen = root.resolve("unplugged")
        seedLibrary(chosen, listOf("newest-book"))
        makeReadOnly(chosen)
        makeReadOnly(primary)

        val choice = chooseDataDirectory(
            explicit = null,
            chosen = chosen,
            primary = primary,
            runtimeLocal = runtimeLocal,
            temp = temp,
        )

        assertEquals(runtimeLocal, choice.path)
        assertTrue(Files.isRegularFile(runtimeLocal.resolve("library/newest-book/doc.json")))
    }

    @Test
    fun anExplicitDirectoryIsHonouredEvenWhenItIsReadOnly() {
        val explicit = root.resolve("explicit")
        Files.createDirectories(explicit)
        makeReadOnly(explicit)

        val choice = chooseDataDirectory(
            explicit = explicit,
            primary = primary,
            runtimeLocal = runtimeLocal,
            temp = temp,
        )

        assertEquals(explicit, choice.path, "an explicit choice is never relocated")
        assertTrue(assertNotNull(choice.notice).contains("不可写"), choice.notice.orEmpty())
        assertFalse(Files.exists(runtimeLocal), "no fallback was seeded behind the user's back")
    }

    @Test
    fun aWritableExplicitDirectoryIsUsedWithoutANotice() {
        val explicit = root.resolve("explicit")
        Files.createDirectories(explicit)
        val choice = chooseDataDirectory(
            explicit = explicit,
            primary = primary,
            runtimeLocal = runtimeLocal,
            temp = temp,
        )
        assertEquals(explicit, choice.path)
        assertNull(choice.notice)
    }

    private fun makeReadOnly(dir: Path) {
        Files.createDirectories(dir)
        // chmod 0555: writable flags on macOS/Unix. Running as root ignores it, and so would this
        // test's negative assertions — the guard below keeps that from turning into a false pass.
        runCatching { Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("r-xr-xr-x")) }
        check(!isWritableDirectory(dir)) { "could not make $dir read-only (running as root?)" }
    }
}
