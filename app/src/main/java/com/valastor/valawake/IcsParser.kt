package com.valastor.valawake

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * Lecteur ICS léger (sans dépendance) : VEVENT, DTSTART/DTEND/DURATION (UTC, TZID, date seule),
 * RRULE DAILY/WEEKLY (INTERVAL, COUNT, UNTIL, BYDAY), EXDATE et RECURRENCE-ID.
 */
object IcsParser {

    private class Prop(val name: String, val params: Map<String, String>, val value: String)

    fun parse(raw: String, calendar: String, nowEpoch: Long = System.currentTimeMillis() / 1000): List<Course> {
        val unfolded = raw.replace("\r\n", "\n").replace("\r", "\n")
            .replace("\n ", "").replace("\n\t", "")

        val blocks = mutableListOf<List<Prop>>()
        var current: MutableList<Prop>? = null
        var nested = 0
        for (line in unfolded.split("\n")) {
            if (line.isBlank()) continue
            val upper = line.uppercase()
            when {
                upper == "BEGIN:VEVENT" -> { current = mutableListOf(); nested = 0 }
                upper == "END:VEVENT" -> { current?.let { blocks.add(it) }; current = null }
                current == null -> {}
                upper.startsWith("BEGIN:") -> nested++
                upper.startsWith("END:") -> nested = maxOf(0, nested - 1)
                nested > 0 -> {}
                else -> parseProp(line)?.let { current?.add(it) }
            }
        }

        // Occurrences redéfinies (RECURRENCE-ID) à ne pas regénérer depuis la RRULE
        val overrides = mutableMapOf<String, MutableSet<Long>>()
        for (b in blocks) {
            val uid = b.firstOrNull { it.name == "UID" }?.value ?: continue
            val rid = b.firstOrNull { it.name == "RECURRENCE-ID" }?.let { parseDate(it) } ?: continue
            overrides.getOrPut(uid) { mutableSetOf() }.add(rid.first)
        }

        val windowStart = nowEpoch - 30L * 86400
        val windowEnd = nowEpoch + 120L * 86400
        val result = mutableListOf<Course>()

        for (b in blocks) {
            fun first(n: String) = b.firstOrNull { it.name == n }
            val dtStart = first("DTSTART") ?: continue
            val (start, dateOnly) = parseDate(dtStart) ?: continue
            var end = first("DTEND")?.let { parseDate(it)?.first }
                ?: first("DURATION")?.let { parseDuration(it.value)?.let { d -> start + d } }
                ?: (start + if (dateOnly) 86400 else 3600)
            if (end < start) end = start

            val title = unescape(first("SUMMARY")?.value ?: "Sans titre")
            val location = unescape(first("LOCATION")?.value ?: "")
            val uid = first("UID")?.value
            val rrule = first("RRULE")

            if (first("RECURRENCE-ID") == null && rrule != null) {
                val rule = rrule.value.split(";").mapNotNull {
                    val kv = it.split("=", limit = 2); if (kv.size == 2) kv[0].uppercase() to kv[1] else null
                }.toMap()
                val zone = zoneFor(dtStart)
                val excluded = b.filter { it.name == "EXDATE" }
                    .flatMap { p -> p.value.split(",").mapNotNull { v -> parseDateValue(v, p.params)?.first } }
                    .toSet()
                val skip = overrides[uid ?: ""] ?: emptySet<Long>()
                val duration = end - start
                for (occ in expand(start, rule, zone, windowStart, windowEnd)) {
                    if (occ in excluded || occ in skip) continue
                    result.add(Course(title, location, occ, occ + duration, calendar))
                }
            } else {
                result.add(Course(title, location, start, end, calendar))
            }
        }
        return result.sortedBy { it.start }
    }

    private fun parseProp(line: String): Prop? {
        var inQuotes = false
        var colon = -1
        for ((i, ch) in line.withIndex()) {
            if (ch == '"') inQuotes = !inQuotes
            if (ch == ':' && !inQuotes) { colon = i; break }
        }
        if (colon < 0) return null
        val head = line.substring(0, colon).split(";")
        val params = head.drop(1).mapNotNull {
            val kv = it.split("=", limit = 2); if (kv.size == 2) kv[0].uppercase() to kv[1].trim('"') else null
        }.toMap()
        return Prop(head[0].uppercase(), params, line.substring(colon + 1))
    }

    private fun zoneFor(p: Prop): ZoneId {
        if (p.value.endsWith("Z")) return ZoneOffset.UTC
        return p.params["TZID"]?.let { resolveZone(it) } ?: PARIS
    }

    private fun resolveZone(id: String): ZoneId? = try {
        ZoneId.of(id)
    } catch (e: Exception) {
        val l = id.lowercase()
        if ("romance" in l || "w. europe" in l || "paris" in l) ZoneId.of("Europe/Paris") else null
    }

    private fun parseDate(p: Prop) = parseDateValue(p.value, p.params)

    /** @return (epoch secondes, date seule ?) */
    private fun parseDateValue(raw: String, params: Map<String, String>): Pair<Long, Boolean>? {
        val v = raw.trim()
        val utc = v.endsWith("Z")
        val d = v.removeSuffix("Z")
        if (d.length < 8) return null
        return try {
            val date = LocalDate.of(d.substring(0, 4).toInt(), d.substring(4, 6).toInt(), d.substring(6, 8).toInt())
            val dateOnly = params["VALUE"]?.uppercase() == "DATE" || d.length == 8
            if (dateOnly) {
                date.atStartOfDay(PARIS).toEpochSecond() to true
            } else {
                val time = LocalDateTime.of(date, java.time.LocalTime.of(
                    d.substring(9, 11).toInt(), d.substring(11, 13).toInt(),
                    if (d.length >= 15) d.substring(13, 15).toInt() else 0))
                val zone = when {
                    utc -> ZoneOffset.UTC
                    params["TZID"] != null -> resolveZone(params["TZID"]!!) ?: PARIS
                    else -> PARIS
                }
                time.atZone(zone).toEpochSecond() to false
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun parseDuration(raw: String): Long? = try {
        Duration.parse(raw.trim()).seconds
    } catch (e: Exception) {
        null
    }

    private fun expand(start: Long, rule: Map<String, String>, zone: ZoneId, windowStart: Long, windowEnd: Long): List<Long> {
        val interval = rule["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val count = rule["COUNT"]?.toIntOrNull()
        val until = rule["UNTIL"]?.let { parseDateValue(it, emptyMap())?.first }
        val first = ZonedDateTime.ofInstant(java.time.Instant.ofEpochSecond(start), zone)
        val out = mutableListOf<Long>()
        var produced = 0

        fun accept(t: Long): Boolean {
            if (until != null && t > until) return false
            if (t > windowEnd) return false
            produced++
            if (count != null && produced > count) return false
            if (t >= windowStart) out.add(t)
            return true
        }

        when (rule["FREQ"]?.uppercase()) {
            "DAILY" -> {
                var i = 0
                while (i < 5000 && accept(first.plusDays((i * interval).toLong()).toEpochSecond())) i++
            }
            "WEEKLY" -> {
                val days = rule["BYDAY"]?.split(",")?.mapNotNull { dayOf(it.takeLast(2)) }?.sortedBy { it.value }
                    ?: listOf(first.dayOfWeek)
                val weekStart = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                var w = 0
                outer@ while (w < 1000) {
                    val ws = weekStart.plusWeeks((w * interval).toLong())
                    if (ws.toEpochSecond() > windowEnd) break
                    for (d in days) {
                        val occ = ws.plusDays((d.value - 1).toLong())
                        if (occ.isBefore(first)) continue
                        if (!accept(occ.toEpochSecond())) break@outer
                    }
                    w++
                }
            }
            else -> out.add(start)
        }
        return out
    }

    private fun dayOf(code: String): DayOfWeek? = when (code.uppercase()) {
        "MO" -> DayOfWeek.MONDAY; "TU" -> DayOfWeek.TUESDAY; "WE" -> DayOfWeek.WEDNESDAY
        "TH" -> DayOfWeek.THURSDAY; "FR" -> DayOfWeek.FRIDAY; "SA" -> DayOfWeek.SATURDAY
        "SU" -> DayOfWeek.SUNDAY; else -> null
    }

    private fun unescape(s: String): String {
        val sb = StringBuilder()
        var esc = false
        for (ch in s) {
            if (esc) { sb.append(if (ch == 'n' || ch == 'N') '\n' else ch); esc = false }
            else if (ch == '\\') esc = true
            else sb.append(ch)
        }
        return sb.toString().trim()
    }
}
