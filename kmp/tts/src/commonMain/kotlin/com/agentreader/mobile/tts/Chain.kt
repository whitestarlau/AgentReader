package com.agentreader.mobile.tts

import kotlinx.coroutines.CancellationException

/**
 * Which engines a request may use, and in what order.
 *
 * | mode         | order                          | cross-class fallback |
 * |--------------|--------------------------------|----------------------|
 * | auto         | last success → online → local  | yes                  |
 * | online-first | online → local                 | yes                  |
 * | local-first  | local → online                 | yes                  |
 * | local-only   | local                          | **no**               |
 * | online-only  | online                         | **no**               |
 *
 * Two deliberate details, ported from the desktop app:
 *
 * - **`auto` is sticky.** The engine that just worked is the best guess for the next sentence;
 *   without it, a flaky online engine costs a timeout on every sentence.
 * - **`*-only` never crosses classes.** "仅本地" is a promise: if nothing local is available the
 *   chain is empty and the caller says so, instead of quietly going online.
 *
 * Pure function on purpose: no platform code, so it is unit-testable.
 */
fun buildChain(
    available: List<String>,
    isLocal: (String) -> Boolean,
    mode: TtsEngineMode,
    pinned: String? = null,
    lastGood: String? = null,
): List<String> {
    if (available.isEmpty()) return emptyList()

    val local = ArrayList<String>()
    val online = ArrayList<String>()
    for (id in available) (if (isLocal(id)) local else online).add(id)

    fun withPin(ids: List<String>): List<String> {
        if (pinned == null || pinned !in ids) return ids
        return listOf(pinned) + ids.filter { it != pinned }
    }

    return when (mode) {
        TtsEngineMode.LocalOnly -> withPin(local)
        TtsEngineMode.OnlineOnly -> withPin(online)
        TtsEngineMode.LocalFirst -> withPin(local) + withPin(online)
        TtsEngineMode.OnlineFirst -> withPin(online) + withPin(local)
        TtsEngineMode.Auto -> {
            // The pin (explicit, rare) then the last success, then online, then the device.
            val sticky = listOfNotNull(pinned, lastGood).filter { it in available }
            val rest = (online + local).filter { it !in sticky }
            (sticky + rest).distinct()
        }
    }
}

/** Why the chain is empty — the message has to be actionable, not generic. */
fun emptyChainMessage(mode: TtsEngineMode): String = when (mode) {
    TtsEngineMode.LocalOnly ->
        "仅本地模式：这台设备没有可用的本机语音。请安装系统语音包，或把「引擎策略」改成自动。"

    TtsEngineMode.OnlineOnly ->
        "仅在线模式：当前没有可用的在线引擎。检查网络后重试，或把「引擎策略」改成自动。"

    else -> "这台设备没有可用的朗读引擎（系统语音可能未安装）"
}

/**
 * Runs one segment through the fallback chain.
 *
 * The "last good engine" memory lives here: [speak] remembers which engine actually produced
 * speech, so the next sentence starts with it instead of timing out again.
 */
class TtsChain(
    private val engines: List<TtsEngine>,
    /** Settable: the user can change the policy in settings while a page is being read. */
    var mode: TtsEngineMode = TtsEngineMode.Auto,
    private val pinned: String? = null,
) {
    /** The engine that most recently spoke successfully (for `auto`). */
    var lastGood: String? = null
        private set

    /** Engines that failed since the last success; they are tried last within their class. */
    private val failed = mutableSetOf<String>()

    fun chain(): List<String> {
        val available = engines.map { it.id }
        val ordered = buildChain(
            available = available,
            isLocal = { id -> engines.firstOrNull { it.id == id }?.offline ?: false },
            mode = mode,
            pinned = pinned,
            lastGood = lastGood,
        )
        if (failed.isEmpty()) return ordered
        // Keep the order, but push engines that just failed behind the ones that have not.
        return ordered.filter { it !in failed } + ordered.filter { it in failed }
    }

    /** Tries each engine in order; returns the outcome of the first that speaks. */
    suspend fun speak(request: SpeakRequest): SpeakOutcome {
        val order = chain()
        if (order.isEmpty()) {
            return SpeakOutcome.Failed(TtsError(TtsErrorCode.Unavailable, emptyChainMessage(mode)))
        }
        var lastError: TtsError? = null
        for (id in order) {
            val engine = engines.firstOrNull { it.id == id } ?: continue
            if (!engine.isAvailable()) {
                failed += id
                lastError = TtsError(TtsErrorCode.Unavailable, "${engine.label}不可用")
                continue
            }
            when (val outcome = engine.speak(request)) {
                SpeakOutcome.Spoken -> {
                    lastGood = id
                    failed -= id
                    return outcome
                }

                // The user stopped it: that is not the engine's fault, so no fallback.
                SpeakOutcome.Stopped -> return outcome

                is SpeakOutcome.Failed -> {
                    failed += id
                    lastError = outcome.error
                }
            }
        }
        return SpeakOutcome.Failed(
            lastError ?: TtsError(TtsErrorCode.Unavailable, emptyChainMessage(mode)),
        )
    }

    /**
     * Warms the engine that would speak [request] next, so the voice does not wait on the network
     * between two sentences.
     *
     * Best effort by design: it runs while the current sentence is playing, so it never throws and
     * never touches the failure memory — a prefetch that fails must not demote an engine that is
     * working, nor promote one that is not.
     */
    suspend fun prepare(request: SpeakRequest) {
        for (id in chain()) {
            val engine = engines.firstOrNull { it.id == id } ?: continue
            val ready = try {
                engine.isAvailable()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                false
            }
            if (!ready) continue
            try {
                engine.prepare(request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Warming is best effort: the sentence's own speak() reports any real failure.
            }
            return
        }
    }

    fun stop() = engines.forEach { it.stop() }

    fun close() = engines.forEach { it.close() }

    /** Clears the failure memory, e.g. after the user plugged in headphones or changed settings. */
    fun reset() {
        failed.clear()
        lastGood = null
    }
}
