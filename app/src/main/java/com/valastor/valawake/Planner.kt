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
