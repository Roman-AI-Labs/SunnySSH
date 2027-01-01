package com.sunnyssh.app.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

object Format {
    private val timeFormatter = DateTimeFormatter.ofPattern("MMM d, HH:mm:ss", Locale.US).withZone(ZoneId.systemDefault())
    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm", Locale.US).withZone(ZoneId.systemDefault())

    fun money(value: Double?, currency: String = ""): String {
        if (value == null || !value.isFinite()) return "—"
        val suffix = if (currency.isBlank()) "" else " $currency"
        return String.format(Locale.US, "%.2f%s", value, suffix)
    }

    fun price(value: Double?): String {
        if (value == null || !value.isFinite()) return "—"
        return if (abs(value) >= 1000.0) {
            String.format(Locale.US, "%.2f", value)
        } else {
            String.format(Locale.US, "%.6g", value)
        }
    }

    fun pct(value: Double?, signed: Boolean = true): String {
        if (value == null || !value.isFinite()) return "—"
        return if (signed) String.format(Locale.US, "%+.2f%%", value * 100.0)
        else String.format(Locale.US, "%.2f%%", value * 100.0)
    }

    fun time(millis: Long): String = timeFormatter.format(Instant.ofEpochMilli(millis))
    fun dateTime(millis: Long): String = dateFormatter.format(Instant.ofEpochMilli(millis))
    fun shorten(text: String, max: Int): String = if (text.length <= max) text else text.take(max - 1) + "…"
}
