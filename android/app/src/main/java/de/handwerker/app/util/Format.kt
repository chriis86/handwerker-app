package de.handwerker.app.util

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dDate = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY)
private val dDay = DateTimeFormatter.ofPattern("EEE, dd.MM.yyyy", Locale.GERMANY)
private val dMonth = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMANY)

fun today(): String = LocalDate.now().toString()
fun nowTime(): String = LocalTime.now().withSecond(0).withNano(0).toString().take(5)

fun parseDate(s: String?): LocalDate? = runCatching { LocalDate.parse(s) }.getOrNull()

fun fmtDate(s: String?): String = parseDate(s)?.format(dDate) ?: ""
fun fmtDay(s: String?): String = parseDate(s)?.format(dDay) ?: ""
fun fmtMonth(d: LocalDate): String = d.format(dMonth).replaceFirstChar { it.uppercase() }

fun fmtNum(d: Double): String {
    val r = Math.round(d * 1000.0) / 1000.0
    return if (r == Math.floor(r) && kotlin.math.abs(r) < 1e12) r.toLong().toString()
    else String.format(Locale.GERMANY, "%.3f", r).trimEnd('0').trimEnd(',')
}

fun parseNum(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

fun hmToMin(s: String?): Int? = runCatching {
    val (h, m) = s!!.split(":")
    h.trim().toInt() * 60 + m.trim().toInt()
}.getOrNull()

fun minToHm(min: Int): String = "%d:%02d".format(min / 60, kotlin.math.abs(min % 60))

fun fmtHours(min: Int): String = "${minToHm(min)} h"

fun fmtDateTime(ms: Long): String {
    if (ms <= 0) return "noch nie"
    val dt = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
    return dt.format(DateTimeFormatter.ofPattern("dd.MM. HH:mm", Locale.GERMANY))
}
