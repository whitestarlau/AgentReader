package com.agentreader.mobile.tts

/**
 * The two date conversions the Edge protocol needs, in common code.
 *
 * `X-Timestamp` wants a human date (anything readable), and the clock-skew retry needs to read the
 * server's `Date` header. Both are RFC 1123; kotlinx-datetime would do it, but it is not a
 * dependency of this module and the arithmetic is fifteen lines (Howard Hinnant's civil-from-days).
 */
private const val SECONDS_PER_DAY = 86_400L
private const val MS_PER_DAY = SECONDS_PER_DAY * 1000L

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val WEEKDAYS = listOf("Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed")

/** `<util>` in the original sense: floor division for negatives. */
private fun floorDiv(value: Long, by: Long): Long {
    val quotient = value / by
    return if (value % by != 0L && (value xor by) < 0) quotient - 1 else quotient
}

private fun floorMod(value: Long, by: Long): Long = value - floorDiv(value, by) * by

/** Days since 1970-01-01 → (year, month, day), month 1..12. */
private fun civilFromDays(days: Long): Triple<Int, Int, Int> {
    val z = days + 719_468
    val era = floorDiv(z, 146_097)
    val dayOfEra = z - era * 146_097
    val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
    val year = yearOfEra + era * 400
    val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
    val monthPart = (5 * dayOfYear + 2) / 153
    val day = dayOfYear - (153 * monthPart + 2) / 5 + 1
    val month = if (monthPart < 10) monthPart + 3 else monthPart - 9
    return Triple((if (month <= 2) year + 1 else year).toInt(), month.toInt(), day.toInt())
}

/** (year, month, day) → days since 1970-01-01. */
private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
    val y = (if (month <= 2) year - 1 else year).toLong()
    val era = floorDiv(y, 400)
    val yearOfEra = y - era * 400
    val monthPart = if (month > 2) month - 3 else month + 9
    val dayOfYear = (153 * monthPart + 2) / 5 + day - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return era * 146_097 + dayOfEra - 719_468
}

/** `Sat, 06 Dec 2025 13:00:00 GMT` */
internal fun httpDate(nowMs: Long): String {
    val days = floorDiv(nowMs, MS_PER_DAY)
    val secondsOfDay = floorMod(nowMs, MS_PER_DAY) / 1000
    val (year, month, day) = civilFromDays(days)
    val weekday = WEEKDAYS[floorMod(days, 7L).toInt()]
    val hour = secondsOfDay / 3600
    val minute = secondsOfDay % 3600 / 60
    val second = secondsOfDay % 60
    fun pad(value: Number) = value.toString().padStart(2, '0')
    return "$weekday, ${pad(day)} ${MONTHS[month - 1]} $year ${pad(hour)}:${pad(minute)}:${pad(second)} GMT"
}

/** Reads the same shape back; null when the header is missing or unrecognised. */
internal fun parseHttpDate(text: String): Long? {
    if (text.isBlank()) return null
    val match = Regex("""(\d{1,2})\s+([A-Za-z]{3})\s+(\d{4})\s+(\d{2}):(\d{2}):(\d{2})""").find(text) ?: return null
    val (dayText, monthText, yearText, hourText, minuteText, secondText) = match.destructured
    val month = MONTHS.indexOfFirst { it.equals(monthText, ignoreCase = true) } + 1
    if (month == 0) return null
    val days = daysFromCivil(
        year = yearText.toIntOrNull() ?: return null,
        month = month,
        day = dayText.toIntOrNull() ?: return null,
    )
    val seconds = (hourText.toIntOrNull() ?: return null) * 3600L +
        (minuteText.toIntOrNull() ?: return null) * 60L +
        (secondText.toIntOrNull() ?: return null)
    return days * MS_PER_DAY + seconds * 1000
}
