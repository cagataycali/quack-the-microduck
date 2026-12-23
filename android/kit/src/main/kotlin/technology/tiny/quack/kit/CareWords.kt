package technology.tiny.quack.kit

import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs

/** Numbers and names of the robot, as a person says them. The same words as the dashboard's Care page. */
object CareWords {
    /** Shown when an answer was lost on the way: the robot may have done it or not. */
    const val away = "Connection lost before confirmation. Check the current state before trying again."

    /** Whether the phone shows 24 hours. The app sets it; null does as the region does. */
    @Volatile var hours24: Boolean? = null
    /** The app speaks English, with the numbers and dates of the phone's region. */
    private val locale: Locale
        get() = runCatching { Locale.Builder().setLanguage("en").setRegion(Locale.getDefault().country).build() }.getOrDefault(Locale.ENGLISH)

    /** Why it is offline. The server's reasons are sentences for people, except the one for a duck that fell silent. */
    internal fun offline(reason: String): String = when (reason) {
        "" -> "The dashboard cannot reach it. Is it switched on and near?"
        "Stale robot telemetry" -> "It stopped answering. Is it still switched on and near its Wi-Fi?"
        else -> reason
    }
    fun span(seconds: Double): String {
        if (!seconds.isFinite()) return "—"
        val minutes = seconds / 60; val hours = seconds / 3600; val days = seconds / 86400
        return if (days >= 2) "${near(days)} days" else if (hours >= 1.5) "${fixed(hours, if (hours < 10) 1 else 0)} h"
        else if (minutes >= 1.5) "${near(minutes)} min" else "${near(seconds)} s"
    }
    fun size(bytes: Double): String =
        if (bytes >= 1e9) "${fixed(bytes / 1e9, if (bytes >= 1e10) 0 else 1)} GB"
        else if (bytes >= 1e6) "${fixed(bytes / 1e6, if (bytes > 1e7) 0 else 1)} MB" else "${fixed(bytes / 1e3, 0)} kB"
    fun day(ts: Double): String = day(instant(ts))
    /** `long` spells out the month. */
    fun day(date: Instant, long: Boolean = false, time: Boolean = true): String {
        var pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
            if (long) FormatStyle.LONG else FormatStyle.MEDIUM, if (time) FormatStyle.SHORT else null, IsoChronology.INSTANCE, locale,
        )
        if (hours24 == true) pattern = pattern.replace(halfDay, "HH:mm")
        else if (hours24 == false && 'h' !in pattern) pattern = pattern.replace("HH:mm", "h:mm a").replace("H:mm", "h:mm a")
        return DateTimeFormatter.ofPattern(pattern, locale).withZone(ZoneId.systemDefault()).format(date)
    }
    private val halfDay = Regex("h{1,2}:mm[\\s\\u202F\\u00A0]*[aB]")

    fun number(value: Double, unit: String = ""): String {
        val text = decimal(value, if (value == value.rounded()) 0 else if (abs(value) < 10) 2 else 1)
        return if (unit.isEmpty()) text else if (unit.startsWith("°")) text + (if (unit == "°C") " °C" else unit) else "$text $unit"
    }
    /** Always as many digits after the point: "7.90". */
    fun fixed(value: Double, digits: Int): String = decimal(value, digits, digits, grouped = false)
    /** A number for a field that somebody edits and [triple] reads again: a point and nothing else, in every region. */
    fun typed(value: Double): String = decimal(value, 4, grouped = false, locale = Locale.ROOT)

    private fun decimal(value: Double, most: Int, least: Int = 0, grouped: Boolean = true, locale: Locale = this.locale): String =
        NumberFormat.getNumberInstance(locale).run {
            maximumFractionDigits = most; minimumFractionDigits = least; isGroupingUsed = grouped; roundingMode = RoundingMode.HALF_EVEN
            format(value).let { if (it == "-0") "0" else it }
        }

    /** "left_hip_yaw" or "ground-pick" → "Left hip yaw", "Ground pick" */
    fun spoken(key: String): String = key.replace("-", " ").titled
    /** Any value in one line. */
    fun plain(j: JSON): String = when (j) {
        is JSON.Number -> decimal(j.value, 4, grouped = false)
        is JSON.Arr -> if (j.items.isEmpty()) "—" else j.items.joinToString(" · ", transform = ::plain)
        is JSON.Obj -> if (j.entries.isEmpty()) "—" else j.entries.toSortedMap().entries.joinToString(" / ") { "${spoken(it.key)} ${plain(it.value)}" }
        else -> j.text
    }
    /** Three numbers a person typed, for a motion's command. Null when it is anything else. */
    fun triple(text: String): List<Double>? {
        val parts = text.split(' ', ';', ',', '\n', '\r', '\t').filter { it.isNotEmpty() }.map { it.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return null }
        return parts.takeIf { it.size == 3 }
    }
}
