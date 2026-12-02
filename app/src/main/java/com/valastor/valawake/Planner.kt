package com.valastor.valawake

import java.time.LocalDate
import java.time.ZoneId

/** Calcule les réveils des prochains jours à partir des cours et des réglages. */
object Planner {

    fun plan(courses: List<Course>, s: Settings, nowEpoch: Long = System.currentTimeMillis() / 1000, days: Int = 14): List<DayPlan> {
        val zone = PARIS
        val today = LocalDate.now(PARIS)
        // Cours qui comptent : pas férié / vacances, pas une matière ignorée
        val byDay = courses
            .filter { !it.isHoliday && it.title !in s.ignoredSubjects }
            .groupBy { it.date }

        return (0 until days).map { i ->
            val date = today.plusDays(i.toLong())
            val first = byDay[date]?.minByOrNull { it.start }
            when {
                first == null -> DayPlan(date, null, emptyList(), DayStatus.NO_COURSE)
                !s.enabled -> DayPlan(date, first, emptyList(), DayStatus.DISABLED)
                date.toString() in s.skippedDays -> DayPlan(date, first, emptyList(), DayStatus.SKIPPED)
                s.limitEnabled && first.zoned.toLocalTime().let { it.hour * 60 + it.minute } >= s.limitMinutes ->
                    DayPlan(date, first, emptyList(), DayStatus.TOO_LATE)
                else -> {
                    val alarms = s.offsets.distinct().sortedDescending().map { off ->
                        PlannedAlarm(first.start - off * 60L, off, first.title, first.start, first.location)
                    }.filter { it.trigger > nowEpoch }
                    DayPlan(date, first, alarms, if (alarms.isEmpty()) DayStatus.PASSED else DayStatus.ALARMS)
                }
            }
        }
    }

    /** Tous les réveils à venir, dans l'ordre. */
    fun upcomingAlarms(courses: List<Course>, s: Settings): List<PlannedAlarm> =
        plan(courses, s).flatMap { it.alarms }.sortedBy { it.trigger }
}

/** Calcul de la prochaine sonnerie d'un réveil manuel (heure du téléphone). */
object ManualPlanner {
    private val SHORT = listOf("Lun", "Mar", "Mer", "Jeu", "Ven", "Sam", "Dim")
    private val LONG = listOf("Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche")

    /** Prochain déclenchement en secondes epoch, ou null si désactivé. */
    fun nextTrigger(a: ManualAlarm, now: java.time.ZonedDateTime = java.time.ZonedDateTime.now()): Long? {
        if (!a.enabled) return null
        val time = java.time.LocalTime.of(a.hour, a.minute)
        for (i in 0..7) {
            val day = now.toLocalDate().plusDays(i.toLong())
            if (a.days.isNotEmpty() && day.dayOfWeek.value !in a.days) continue
            val t = java.time.ZonedDateTime.of(day, time, now.zone)
            if (t.isAfter(now)) return t.toEpochSecond()
        }
        return null
    }

    /** « Une fois », « Tous les jours », « En semaine », « Week-end », « Samedi », « Lun, Mer, Ven »… */
    fun describeDays(days: Set<Int>): String = when {
        days.isEmpty() -> "Une fois"
        days.size == 7 -> "Tous les jours"
        days == setOf(1, 2, 3, 4, 5) -> "En semaine"
        days == setOf(6, 7) -> "Week-end"
        days.size == 1 -> LONG[days.first() - 1]
        else -> days.sorted().joinToString(", ") { SHORT[it - 1] }
    }

    /** « dans 7 h 12 min » */
    fun formatIn(trigger: Long, nowEpoch: Long = System.currentTimeMillis() / 1000): String {
        val min = ((trigger - nowEpoch + 59) / 60).coerceAtLeast(0)
        val d = min / 1440; val h = (min % 1440) / 60; val m = min % 60
        return "dans " + when {
            d > 0 -> "$d j $h h"
            h > 0 -> "$h h ${"%02d".format(m)}"
            else -> "$m min"
        }
    }
}
