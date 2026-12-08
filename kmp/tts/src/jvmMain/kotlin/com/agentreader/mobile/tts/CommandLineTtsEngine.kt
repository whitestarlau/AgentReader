package com.agentreader.mobile.tts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * The desktop voice, via the OS command-line synthesizer.
 *
 * macOS ships `say`; Linux often has `spd-say` (Speech Dispatcher). Neither needs a model or a
 * download, and both honour `stop` by killing the process. Windows has no equivalent that is worth
 * shelling out to, so [isAvailable] reports false there and the reader hides the feature.
 */
class CommandLineTtsEngine(
    /** A voice picked in 设置 → 朗读, from settings; null keeps the system default. */
    initialVoice: String? = null,
) : TtsEngine, SystemVoiceEngine {

    private val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")

    @Volatile
    private var selectedVoice: String? = initialVoice

    override val id: String = "system"
    override val label: String = if (isMac) "本机语音（say）" else "本机语音（Speech Dispatcher）"
    override val offline: Boolean get() = true

    @Volatile
    private var process: Process? = null

    override suspend fun isAvailable(): Boolean = executable() != null

    private fun executable(): String? = when {
        isMac && commandExists("say") -> "say"
        commandExists("spd-say") -> "spd-say"
        else -> null
    }

    private fun commandExists(name: String): Boolean = runCatching {
        val path = System.getenv("PATH").orEmpty()
        path.split(':').any { dir -> java.io.File(dir, name).canExecute() }
    }.getOrDefault(false)

    override suspend fun speak(request: SpeakRequest): SpeakOutcome {
        if (request.text.isBlank()) {
            return SpeakOutcome.Failed(TtsError(TtsErrorCode.BadInput, "没有可朗读的文字"))
        }
        val binary = executable()
            ?: return SpeakOutcome.Failed(TtsError(TtsErrorCode.Unavailable, "这台机器没有可用的命令行朗读程序"))

        // No `-v`: macOS picks a voice that can read the text, and enumerating voices means
        // running `say -v ?`, which happily waits on stdin and hangs a headless run.
        val argv = if (binary == "say") {
            buildList {
                add("say")
                selectedVoice?.let { voice -> addAll(listOf("-v", voice)) }
                // `say` takes words per minute; 175 is its own default at rate 1.0.
                addAll(listOf("-r", (175 * request.rate).toInt().coerceIn(80, 400).toString()))
                add(request.text)
            }
        } else {
            buildList {
                add("spd-say")
                addAll(listOf("-r", ((request.rate - 1f) * 100).toInt().coerceIn(-100, 100).toString()))
                addAll(listOf("-w", request.text))
            }
        }

        return withContext(Dispatchers.IO) {
            val started = runCatching {
                ProcessBuilder(argv)
                    .redirectErrorStream(true)
                    // A GUI app has no terminal: never let the child inherit (and wait on) stdin.
                    // `Redirect.DISCARD` is output-only, so point stdin at the null device.
                    .redirectInput(ProcessBuilder.Redirect.from(java.io.File(nullDevice())))
                    .start()
            }
                .getOrElse {
                    return@withContext SpeakOutcome.Failed(
                        TtsError(TtsErrorCode.Engine, "启动朗读程序失败：${it.message}"),
                    )
                }
            process = started
            try {
                val finished = started.waitFor(120, TimeUnit.SECONDS)
                when {
                    !finished -> {
                        started.destroyForcibly()
                        SpeakOutcome.Failed(TtsError(TtsErrorCode.Engine, "朗读超时"))
                    }

                    started.exitValue() == 0 -> SpeakOutcome.Spoken
                    // A killed process is a user stop, not a failure.
                    else -> SpeakOutcome.Stopped
                }
            } finally {
                process = null
            }
        }
    }

    // --- the settings page's view of this engine ------------------------------------------------

    override suspend fun status(): SystemVoiceStatus {
        val binary = executable()
            ?: return SystemVoiceStatus(false, "这台机器没有可用的命令行朗读程序")
        return SystemVoiceStatus(
            available = true,
            detail = if (binary == "say") "已就绪（macOS say）" else "已就绪（Speech Dispatcher）",
            current = selectedVoice.orEmpty(),
        )
    }

    /**
     * `say -v ?` lists the installed voices, one per line: `Tingting  zh_CN  # 您好，我叫Ting-Ting。`
     * The locale is the last token before the comment, because macOS names can carry spaces
     * ("Eddy (English (UK))"). Its stdin is the null device: without that it waits on a terminal
     * that a GUI app does not have.
     */
    override suspend fun voices(): List<SystemVoice> {
        if (!isMac || executable() != "say") return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val listing = ProcessBuilder("say", "-v", "?")
                    .redirectErrorStream(true)
                    .redirectInput(ProcessBuilder.Redirect.from(java.io.File(nullDevice())))
                    .start()
                val text = listing.inputStream.bufferedReader().use { it.readText() }
                if (!listing.waitFor(3, TimeUnit.SECONDS)) {
                    listing.destroyForcibly()
                    return@runCatching emptyList<SystemVoice>()
                }
                text.lineSequence().mapNotNull { line ->
                    val body = line.substringBefore('#').trim()
                    if (body.isEmpty()) return@mapNotNull null
                    val tokens = body.split(Regex("\\s+"))
                    if (tokens.size < 2) return@mapNotNull null
                    val locale = tokens.last()
                    if (!locale.startsWith("zh")) return@mapNotNull null
                    val name = tokens.dropLast(1).joinToString(" ")
                    // macOS 26 names carry their locale: "Eddy (中文（中国大陆）)". The chip only
                    // needs "Eddy"; the id has to stay exact because `say -v` matches on it.
                    val tag = locale.replace('_', '-')
                    val label = name.substringBefore(" (").trim().ifEmpty { name } + languageSuffix(tag)
                    SystemVoice(id = name, label = label, languageTag = tag)
                }.toList()
            }.getOrDefault(emptyList())
        }
    }

    override suspend fun selectVoice(id: String?) {
        selectedVoice = id
    }

    override suspend fun audition(text: String, rate: Float): SpeakOutcome =
        speak(SpeakRequest(text, rate = rate))

    /** macOS keeps voices in System Settings → Accessibility; nothing per-app to open. */
    override fun canOpenSystemSettings(): Boolean = false

    override fun openSystemSettings(): Boolean = false

    private fun nullDevice(): String =
        if (System.getProperty("os.name").orEmpty().lowercase().contains("win")) "NUL" else "/dev/null"

    override fun stop() {
        process?.let { proc ->
            runCatching { proc.destroy() }
            process = null
        }
    }

    override fun close() = stop()
}
