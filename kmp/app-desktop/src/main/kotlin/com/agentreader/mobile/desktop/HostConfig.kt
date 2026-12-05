package com.agentreader.mobile.desktop

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Properties

/**
 * The desktop host's own preferences — today only "where should the library live".
 *
 * Kept deliberately **outside** the library. The point of the setting is to escape a library
 * directory that has turned unwritable (a locked volume, a sandboxed shell), so a pointer stored
 * inside it would be unreadable exactly when it is needed. The first writable candidate is used for
 * writes, and every candidate is consulted on read, so a choice made on one launch is found by the
 * next even if the first location was unavailable at the time.
 */
internal object HostConfig {

    private const val KEY_DATA_DIR = "dataDir"

    /** `host.properties` beside the library, then a dot directory in home, then the temp dir. */
    internal fun candidates(
        data: Path = platformDataDir(),
        home: Path = Paths.get(System.getenv("HOME") ?: System.getProperty("user.home") ?: "."),
        temp: Path = Paths.get(System.getProperty("java.io.tmpdir") ?: "."),
    ): List<Path> = listOf(
        data.resolve("host.properties"),
        home.resolve(".agentreader").resolve("host.properties"),
        temp.resolve("agentreader-host.properties"),
    )

    /** The stored choice, or null when the user never changed it. */
    fun read(files: List<Path> = candidates()): Path? {
        for (file in files) {
            if (!Files.isRegularFile(file)) continue
            val properties = runCatching {
                Files.newInputStream(file).use { stream -> Properties().apply { load(stream) } }
            }.getOrNull() ?: continue
            val value = properties.getProperty(KEY_DATA_DIR)?.trim().orEmpty()
            if (value.isNotEmpty()) return runCatching { Paths.get(value) }.getOrNull()
        }
        return null
    }

    /** Stores [dataDir], or clears the preference when it is null ("恢复默认"). */
    fun write(dataDir: Path?, files: List<Path> = candidates()): Boolean {
        val target = files.firstOrNull { file ->
            val parent = file.parent ?: return@firstOrNull false
            isWritableDirectory(parent)
        } ?: return false
        return runCatching {
            Files.createDirectories(target.parent)
            val properties = Properties().apply {
                if (dataDir != null) setProperty(KEY_DATA_DIR, dataDir.toAbsolutePath().normalize().toString())
            }
            Files.newOutputStream(target).use { stream ->
                properties.store(stream, "AgentReader desktop host settings — edit by hand is fine")
            }
            true
        }.getOrDefault(false)
    }
}
