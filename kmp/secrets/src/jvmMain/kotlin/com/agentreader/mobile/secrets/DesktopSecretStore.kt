package com.agentreader.mobile.secrets

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The macOS login keychain, through `/usr/bin/security`.
 *
 * The JVM has no keystore that another app cannot read, so on macOS the right home for a credential
 * is the login keychain — the same one the Electron build used via `safeStorage`. Linux/Windows have
 * no comparably universal store, so they get a `0600` file and a warning in the docs.
 */
class DesktopSecretStore(
    private val namespace: String,
    directory: String,
) : SecretStore {

    private val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
    private val fallback = File(directory, "secrets.properties")
    private val lock = Any()

    override fun get(key: String): String? = when {
        isMac -> keychainFind(key)
        else -> readFallback()[key]
    }

    override fun put(key: String, value: String?) {
        if (isMac) {
            if (value.isNullOrBlank()) keychainDelete(key) else keychainAdd(key, value)
        } else {
            synchronized(lock) {
                val all = readFallback().toMutableMap()
                if (value.isNullOrBlank()) all.remove(key) else all[key] = value
                writeFallback(all)
            }
        }
    }

    // --- keychain ------------------------------------------------------------------

    private fun keychainFind(key: String): String? = runCatching {
        val process = ProcessBuilder(
            "security", "find-generic-password",
            "-s", service(key), "-a", key, "-w",
        ).redirectErrorStream(true).redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return@runCatching null
        }
        if (process.exitValue() != 0 || output.isEmpty()) null else output
    }.getOrNull()

    private fun keychainAdd(key: String, value: String) {
        runCatching {
            ProcessBuilder(
                "security", "add-generic-password",
                "-U", "-s", service(key), "-a", key, "-w", value,
                "-T", "/usr/bin/security", "-T", "/usr/libexec/securityd",
            ).redirectErrorStream(true).redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start()
                .also { it.waitFor(10, TimeUnit.SECONDS) }
        }
    }

    private fun keychainDelete(key: String) {
        runCatching {
            ProcessBuilder("security", "delete-generic-password", "-s", service(key), "-a", key)
                .redirectErrorStream(true).redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start()
                .also { it.waitFor(10, TimeUnit.SECONDS) }
        }
    }

    private fun service(key: String): String = "$namespace.$key"

    // --- file fallback --------------------------------------------------------------

    private fun readFallback(): Map<String, String> = runCatching {
        if (!fallback.exists()) return@runCatching emptyMap()
        fallback.readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") && '=' in it }
            .associate { line -> line.substringBefore('=') to line.substringAfter('=') }
    }.getOrDefault(emptyMap())

    private fun writeFallback(values: Map<String, String>) {
        fallback.parentFile?.mkdirs()
        fallback.writeText(values.entries.joinToString("\n") { "${it.key}=${it.value}" })
        runCatching { fallback.setReadable(false, false); fallback.setReadable(true, true) }
        runCatching { fallback.setWritable(false, false); fallback.setWritable(true, true) }
        // Non-macOS: say it plainly, once per process, rather than pretending this is a keystore.
        if (!isMac) {
            System.err.println(
                "[secrets] 这台机器没有系统钥匙串，凭据保存在 ${fallback.absolutePath}（仅本人可读）",
            )
        }
    }
}

actual fun createSecretStore(namespace: String, directory: String): SecretStore =
    DesktopSecretStore(namespace, directory)
