package com.agentreader.mobile.sync

import kotlinx.serialization.Serializable

/** The synced settings body (`settings/state.json` on the remote). */
@Serializable
data class SettingsState(
    val schema: Int = 1,
    val values: Map<String, String> = emptyMap(),
    val mtimes: Map<String, Stamp> = emptyMap(),
    val tombstones: Map<String, Stamp> = emptyMap(),
)

@Serializable
data class SettingsConflict(
    val key: String,
    /** `both-changed` or `delete-vs-modify`. */
    val reason: String,
    val local: String?,
    val remote: String?,
    /** `local` or `remote`: who won. */
    val winner: String,
)

data class SettingsMergeResult(val state: SettingsState, val conflicts: List<SettingsConflict>)

data class SanitizedSettings(val state: SettingsState, val dropped: List<String>)

/**
 * Which settings may leave the machine. The desktop app's rules, ported as they are:
 * credentials, absolute paths, and machine-bound values never enter the sync body — they are
 * **dropped**, not masked, because a masked value becomes a legitimate write on the other side.
 */
object SettingsSanitizer {

    private val LOCAL_ONLY_KEYS = setOf(
        "apiKey",
        "deviceId",
        "ttsSherpaModelDir",
        "ttsSherpaVocoder",
        "syncPassword",
        // The desktop keeps its device id in `sync/config.json`; we keep it in settings.json, so
        // it has to be excluded here too — otherwise two devices trade identities and every sync
        // reports a conflict on this key (and one side's HLC stamps start claiming the other's id).
        "syncDeviceId",
        // Connection settings are per device: a phone reaches the same WebDAV through
        // `10.0.2.2` or a router address while the desktop uses `127.0.0.1`, and the password is
        // local-only anyway. Syncing them means the last device to sync rewrites everyone else's
        // endpoint, which is how we ended up talking to an unreachable address.
        "syncEndpoint",
        "syncUser",
        "syncRoot",
    )

    private val ABS_PATH = Regex("""^(?:/Users/|/home/|/Volumes/|/private/|/opt/|[A-Za-z]:\\)""")
    private val URL_CREDENTIALS = Regex("""[?&](key|token|api[_-]?key|apikey|access_token|auth)=""", RegexOption.IGNORE_CASE)
    private val SECRET_WORD = Regex("""(^|_)(api_?key|apikey|secret|token|passw(or)?d|credential|bearer|auth)($|_)""")

    /** `webSearchApiKey`, `tts.api_key` and `apiKey` match; `ttsMaxChars` does not. */
    fun hasSecretWord(key: String): Boolean {
        val normalized = key
            .replace(Regex("""[.:-]"""), "_")
            .replace(Regex("""([a-z0-9])([A-Z])"""), "$1_$2")
            .lowercase()
        return SECRET_WORD.containsMatchIn(normalized)
    }

    fun isSyncable(key: String, value: String): Boolean {
        if (key in LOCAL_ONLY_KEYS) return false
        if (hasSecretWord(key)) return false
        if (ABS_PATH.containsMatchIn(value)) return false
        if (URL_CREDENTIALS.containsMatchIn(value)) return false
        return true
    }

    fun sanitize(state: SettingsState): SanitizedSettings {
        val values = LinkedHashMap<String, String>()
        val mtimes = LinkedHashMap<String, Stamp>()
        val tombstones = LinkedHashMap<String, Stamp>()
        val dropped = ArrayList<String>()
        for ((key, value) in state.values) {
            if (!isSyncable(key, value)) {
                dropped += key
                continue
            }
            values[key] = value
            state.mtimes[key]?.let { mtimes[key] = it }
        }
        for ((key, stamp) in state.tombstones) {
            if (key in LOCAL_ONLY_KEYS || hasSecretWord(key)) continue
            tombstones[key] = stamp
        }
        return SanitizedSettings(SettingsState(schema = 1, values = values, mtimes = mtimes, tombstones = tombstones), dropped)
    }
}

/**
 * Key-level three-way merge, the same decision table as the desktop app:
 *
 * 1. both sides equal → keep the value, keep the later stamp;
 * 2. one side equals the base → take the other side;
 * 3. no base and one side absent → absence is not a deletion;
 * 4. one side deleted, the other changed → keep the content and report a conflict;
 * 5. no base and both changed → the remote wins (clock order is not trustworthy yet);
 * 6. both changed → later `(at, dev)` wins, value order breaks an exact tie.
 */
fun mergeSettings(
    base: SettingsState?,
    localRaw: SettingsState,
    remoteRaw: SettingsState,
): SettingsMergeResult {
    val baseState = base?.let { SettingsSanitizer.sanitize(it).state }
    val local = SettingsSanitizer.sanitize(localRaw).state
    val remote = SettingsSanitizer.sanitize(remoteRaw).state

    val values = LinkedHashMap<String, String>()
    val mtimes = LinkedHashMap<String, Stamp>()
    val tombstones = LinkedHashMap<String, Stamp>()
    val conflicts = ArrayList<SettingsConflict>()

    fun put(key: String, value: String?, stamp: Stamp?) {
        if (value == null) {
            values.remove(key)
            if (stamp != null) tombstones[key] = stamp
            return
        }
        values[key] = value
        tombstones.remove(key)
        if (stamp != null) mtimes[key] = stamp
    }

    val keys = LinkedHashSet<String>().apply {
        baseState?.values?.keys?.let(::addAll)
        addAll(local.values.keys)
        addAll(remote.values.keys)
        addAll(local.tombstones.keys)
        addAll(remote.tombstones.keys)
    }

    for (key in keys) {
        val baseValue = baseState?.values?.get(key)
        val localValue = local.values[key]
        val remoteValue = remote.values[key]
        val localStamp = local.mtimes[key]
        val remoteStamp = remote.mtimes[key]

        if (localValue == remoteValue) {
            put(key, localValue, maxStamp(localStamp, remoteStamp))
            continue
        }
        if (baseState != null && localValue == baseValue) {
            put(key, remoteValue, remoteStamp)
            continue
        }
        if (baseState != null && remoteValue == baseValue) {
            put(key, localValue, localStamp)
            continue
        }
        if (baseState == null && localValue == null) {
            put(key, remoteValue, remoteStamp)
            continue
        }
        if (baseState == null && remoteValue == null) {
            put(key, localValue, localStamp)
            continue
        }
        if (localValue == null || remoteValue == null) {
            val keepLocal = localValue != null
            put(key, if (keepLocal) localValue else remoteValue, maxStamp(localStamp, remoteStamp))
            conflicts += SettingsConflict(
                key = key,
                reason = "delete-vs-modify",
                local = localValue,
                remote = remoteValue,
                winner = if (keepLocal) "local" else "remote",
            )
            continue
        }
        if (baseState == null) {
            put(key, remoteValue, maxStamp(localStamp, remoteStamp))
            conflicts += SettingsConflict(
                key = key,
                reason = "both-changed",
                local = localValue,
                remote = remoteValue,
                winner = "remote",
            )
            continue
        }

        val order = if (localStamp != null && remoteStamp != null) compareStamps(localStamp, remoteStamp) else 0
        val winner = when {
            order > 0 -> "local"
            order < 0 -> "remote"
            localValue > remoteValue -> "local"
            else -> "remote"
        }
        put(key, if (winner == "local") localValue else remoteValue, maxStamp(localStamp, remoteStamp))
        conflicts += SettingsConflict(
            key = key,
            reason = "both-changed",
            local = localValue,
            remote = remoteValue,
            winner = winner,
        )
    }

    return SettingsMergeResult(
        state = SettingsState(schema = 1, values = values, mtimes = mtimes, tombstones = tombstones),
        conflicts = conflicts,
    )
}

/** The settings snapshot to keep as the next merge's base. */
fun snapshotSettings(values: Map<String, String>, mtimes: Map<String, Stamp>): SettingsState =
    SettingsSanitizer.sanitize(SettingsState(values = values, mtimes = mtimes)).state

/** Merges synced values into the raw settings file without dropping machine-only keys. */
fun overlaySyncedValues(raw: Map<String, String>, synced: Map<String, String>): Map<String, String> {
    val next = LinkedHashMap(raw)
    for ((key, value) in synced) {
        if (!SettingsSanitizer.isSyncable(key, value)) continue
        next[key] = value
    }
    return next
}

/**
 * Applies a full merged state: a syncable key that is absent from [merged] was deleted.
 * Machine-only keys are never touched by sync.
 */
fun applyMergedSettings(raw: Map<String, String>, merged: SettingsState): Map<String, String> {
    val next = LinkedHashMap(raw)
    for (key in next.keys.toList()) {
        val value = next[key] ?: continue
        if (!SettingsSanitizer.isSyncable(key, value)) continue
        if (key !in merged.values) next.remove(key)
    }
    for ((key, value) in merged.values) {
        if (!SettingsSanitizer.isSyncable(key, value)) continue
        next[key] = value
    }
    return next
}
