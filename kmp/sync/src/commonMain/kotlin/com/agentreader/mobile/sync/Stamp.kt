package com.agentreader.mobile.sync

import com.agentreader.mobile.engine.currentTimeMillis
import kotlinx.serialization.Serializable

/**
 * The hybrid logical clock stamp the desktop app writes: `at` strictly increases on one device,
 * `dev` is the device id. Both together are the total order used to settle conflicts.
 */
@Serializable
data class Stamp(val at: Long, val dev: String)

/** Total order `(at, dev)`, as the desktop app compares stamps. */
fun compareStamps(a: Stamp, b: Stamp): Int = when {
    a.at != b.at -> if (a.at < b.at) -1 else 1
    a.dev != b.dev -> if (a.dev < b.dev) -1 else 1
    else -> 0
}

fun maxStamp(a: Stamp?, b: Stamp?): Stamp? = when {
    a == null -> b
    b == null -> a
    else -> if (compareStamps(a, b) >= 0) a else b
}

/**
 * The clock itself. `at` never repeats on one device: two writes in the same millisecond still
 * get different stamps, which is what keeps the merge order deterministic.
 */
class HlcClock(
    val deviceId: String,
    initialAt: Long = 0L,
    private val now: () -> Long = { currentTimeMillis() },
) {
    private var last: Long = maxOf(initialAt, now())

    fun next(): Stamp {
        last = maxOf(now(), last + 1)
        return Stamp(last, deviceId)
    }

    fun lastAt(): Long = last
}
