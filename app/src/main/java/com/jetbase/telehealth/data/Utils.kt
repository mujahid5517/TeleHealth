package com.jetbase.telehealth.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val EARTH_RADIUS_KM = 6371.0

fun formatDateTime(millis: Long, withTime: Boolean = true): String {
    if (millis <= 0L) return "Not set"
    val pattern = if (withTime) "EEE, d MMM yyyy • HH:mm" else "EEE, d MMM yyyy"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
}

fun formatTime(millis: Long): String =
    if (millis <= 0L) "—" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

fun formatDate(millis: Long): String =
    if (millis <= 0L) "—" else SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(millis))

private val EMAIL_PATTERN = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\$")

fun isValidEmail(value: String): Boolean = EMAIL_PATTERN.matches(value.trim())

fun isValidPhone(value: String): Boolean {
    val digits = value.trim().filter { it.isDigit() }
    return digits.length in 7..15
}

/** Returns minutes from midnight, or null when the value is not a valid 24-hour HH:mm string. */
fun parseTimeOfDay(value: String): Int? {
    val parts = value.trim().split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

fun parseDateInput(value: String): Long? = runCatching {
    SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(value.trim())?.time
}.getOrNull()

/** Parses a "yyyy-MM-dd HH:mm" input used by manual availability entry. */
fun parseDateTimeInput(value: String): Long? = runCatching {
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse(value.trim())?.time
}.getOrNull()

fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
    return EARTH_RADIUS_KM * 2 * atan2(sqrt(a), sqrt(1 - a))
}
