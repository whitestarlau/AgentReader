package com.agentreader.mobile.secrets

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Credentials on the desktop: a `0600` file by default, the login keychain on request.
 *
 * The keychain sounds like the obviously-right home, and it was the only home here for a while. It
 * is not obviously right for a local reader app:
 *
 *  - Reading an item is gated by its ACL, so a *new binary* reading an item it did not create can
 *    put a system prompt on screen. Other editors' keys never prompt because you never asked them
 *    to share one.
 *  - The only way to make the CLI able to read without a prompt is to trust `/usr/bin/security`
 *    in the item's ACL — which also means any process running as this user can read it with the
 *    same command. The protection over a `0600` file is then mostly symbolic.
 *  - It can fail outright (locked keychain, sandboxed shell), which is exactly how the API key got
 *    silently dropped.
 *
 * So: the file is the default — same as most CLIs, no prompts, works offline and inside sandboxes.
 * `AGENTREADER_KEYCHAIN=1` switches to the keychain for people who want it, and existing keychain
 * items are still read (file first, so the common path never spawns `security`).
 */
class DesktopSecretStore(
    private val namespace: String,
    directory: String,
    /** Defaults to `AGENTREADER_KEYCHAIN=1` on macOS; tests pass it explicitly. */
    private val useKeychain: Boolean = defaultKeychainPreference(),
) : SecretStore {

    private val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
    private val fallback = File(directory, "secrets.properties")
    private val lock = Any()

    private companion object {
        fun defaultKeychainPreference(): Boolean {
            val mac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
            val flag = System.getenv("AGENTREADER_KEYCHAIN").orEmpty().trim().lowercase()
            return mac && (flag == "1" || flag == "true" || flag == "yes")
        }
    }

    /**
     * Keychain first, then the `0600` file.
     *
     * The fallback is not a nicety: `/usr/bin/security add-generic-password` is refused outright on
     * some machines (sandboxed shells, locked keychains, "Operation not permitted"), and when that
     * only produced a swallowed error the app told the user there was no API key after they had
     * typed one. A key that cannot be read back is worse than a key stored in a 0600 file.
     */
    override fun get(key: String): String? {
        if (useKeychain && isMac) keychainFind(key)?.takeIf { it.isNotEmpty() }?.let { return it }
        readFallback()[key]?.let { return it }
        // Still honour an item stored before the file became the default (and on explicit request).
        return if (isMac) keychainFind(key)?.takeIf { it.isNotEmpty() } else null
    }

    override fun put(key: String, value: String?) {
        if (useKeychain && isMac) {
            val stored = if (value.isNullOrBlank()) {
                keychainDelete(key)
                true
            } else {
                keychainAdd(key, value) && keychainFind(key) == value
            }
            if (stored) {
                // Drop a stale copy from a previous fallback, so the two stores cannot disagree.
                synchronized(lock) {
                    val all = readFallback()
                    if (key in all) {
                        val trimmed = all.toMutableMap()
                        trimmed.remove(key)
                        runCatching { writeFallback(trimmed) }
                    }
                }
                return
            }
            if (value.isNullOrBlank()) return
            System.err.println(
                "[secrets] 钥匙串拒绝写入 $key（登录钥匙串被锁/沙盒/权限），改存 ${fallback.absolutePath}（仅本人可读）",
            )
        }
        synchronized(lock) {
            val all = readFallback().toMutableMap()
            if (value.isNullOrBlank()) all.remove(key) else all[key] = value
            writeFallback(all)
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

    /**
     * Adds (or updates) an item and reports whether it really landed.
     *
     * `-T /usr/libexec/securityd` used to be passed as a second trusted application; that path does
     * not exist on current macOS, so `security` failed with `UNIX[No such file or directory]` and the
     * key was never stored — silently, because the exit code was ignored.
     */
    private fun keychainAdd(key: String, value: String): Boolean = runCatching {
        val process = ProcessBuilder(
            "security", "add-generic-password",
            "-U", "-s", service(key), "-a", key, "-w", value,
            "-T", "/usr/bin/security",
        ).redirectErrorStream(true).redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start()
        // Drain the output, otherwise a chatty `security` can fill the pipe and stall.
        val output = process.inputStream.bufferedReader().readText().trim()
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return@runCatching false
        }
        if (process.exitValue() != 0) {
            System.err.println("[secrets] security add-generic-password 失败：$output")
            false
        } else {
            true
        }
    }.getOrDefault(false)

    private fun keychainDelete(key: String): Boolean = runCatching {
        val process = ProcessBuilder("security", "delete-generic-password", "-s", service(key), "-a", key)
            .redirectErrorStream(true).redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start()
        process.inputStream.bufferedReader().readText()
        process.waitFor(10, TimeUnit.SECONDS)
    }.getOrDefault(false)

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
        // Say it plainly, once per process, rather than pretending this is a keystore.
        if (!isMac || !useKeychain) {
            System.err.println(
                "[secrets] 凭据保存在 ${fallback.absolutePath}（仅本人可读；想要钥匙串请设 AGENTREADER_KEYCHAIN=1）",
            )
        }
    }
}

actual fun createSecretStore(namespace: String, directory: String): SecretStore =
    DesktopSecretStore(namespace, directory)
