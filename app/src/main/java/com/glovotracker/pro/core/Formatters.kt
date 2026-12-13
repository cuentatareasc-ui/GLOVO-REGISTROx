package com.glovotracker.pro.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

object Formatters {
    /** Minutos:segundos (los minutos pueden superar 59). */
    fun mmss(ms: Long): String {
        val total = (ms.coerceAtLeast(0L)) / 1000
        return String.format("%02d:%02d", total / 60, total % 60)
    }

    /** Horas:minutos:segundos. */
    fun hms(ms: Long): String {
        val total = (ms.coerceAtLeast(0L)) / 1000
        return String.format("%d:%02d:%02d", total / 3600, (total % 3600) / 60, total % 60)
    }

    fun clock(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss").format(java.time.Instant.ofEpochMilli(ms).atZone(zone))

    /** Interpreta "HH:mm:ss" (o "HH:mm") en el mismo día que refMs. Devuelve null si es inválido. */
    fun parseOnDateOf(refMs: Long, text: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val t = text.trim()
        val time = try {
            LocalTime.parse(if (t.count { it == ':' } == 1) "$t:00" else t)
        } catch (e: DateTimeParseException) {
            return null
        }
        val date: LocalDate = java.time.Instant.ofEpochMilli(refMs).atZone(zone).toLocalDate()
        return date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }
}
