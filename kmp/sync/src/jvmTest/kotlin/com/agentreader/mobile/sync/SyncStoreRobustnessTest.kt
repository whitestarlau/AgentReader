package com.agentreader.mobile.sync

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A library on a read-only mount must not stop the app from opening: the store is created lazily, so
 * construction succeeds and only the write fails — which the sync screen already reports.
 */
class SyncStoreRobustnessTest {

    private val root: File = Files.createTempDirectory("ar-sync-robust").toFile()

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    @Test
    fun constructionSurvivesAnImpossibleDirectory() {
        // A regular file where a directory is expected: `createDirectories` can never succeed here.
        val blocker = File(root, "blocker").apply { writeText("not a directory") }
        val store = SyncStore(File(blocker, "sync").path)

        // Reaching this line is the assertion: the old constructor threw and killed startup.
        assertTrue(store.readTombstones().isEmpty())
    }

    @Test
    fun writingStillFailsLoudlyWhenTheDirectoryIsImpossible() {
        val blocker = File(root, "blocker2").apply { writeText("not a directory") }
        val store = SyncStore(File(blocker, "sync").path)

        val failed = runCatching { store.writeTombstones(mapOf("abc" to Stamp(1, "dev"))) }.isFailure

        assertTrue(failed, "a write to an impossible path must raise, so the sync report can show it")
    }
}
