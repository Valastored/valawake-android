package com.valastor.valawake

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Un cours lu dans un agenda ICS (heures en secondes epoch). */
data class Course(
    val title: String,
    val location: String,
    val start: Long,
    val end: Long,
    val calendar: String
) {
    val zoned get() = Instant.ofEpochSecond(start).atZone(PARIS)
    val date: LocalDate get() = zoned.toLocalDate()
    val isHoliday: Boolean get() = HOLIDAY_REGEX.containsMatchIn(title)
}

/** Un agenda ajouté par l'utilisateur. */
data class IcsLink(val id: String, val name: String, val url: String)

/** Un réveil prévu. */
data class PlannedAlarm(
    val trigger: Long,          // epoch secondes
    val offsetMinutes: Int,     // combien de temps avant le premier cours
    val courseTitle: String,
    val courseStart: Long,
    val courseLocation: String
)

/** Le programme d'une journée. */
data class DayPlan(
    val date: LocalDate,
    val firstCourse: Course?,
    val alarms: List<PlannedAlarm>,
    val status: DayStatus
)

enum class DayStatus {
    ALARMS,         // des réveils sont prévus
    NO_COURSE,      // pas de cours (ou seulement des cours ignorés / fériés)
    TOO_LATE,       // premier cours après l'heure limite (ex. 12 h)
    SKIPPED,        // désactivé à la main pour ce jour
    PASSED,         // réveils déjà passés
    DISABLED        // ValaWake désactivé
}

// Jours fériés / vacances : jamais de réveil
private val HOLIDAY_REGEX = Regex(
    "(?<![\\p{L}\\d])(f[ée]ri[ée]s?|vacances|cong[ée]s?|holidays?)(?![\\p{L}\\d])",
    RegexOption.IGNORE_CASE
)

/** Fuseau des cours (comme EpiValastor) : on affiche et on calcule toujours en heure de Paris. */
val PARIS: ZoneId = ZoneId.of("Europe/Paris")

/** Un réveil manuel, comme dans l'horloge du téléphone. days : 1 = lundi … 7 = dimanche ; vide = une seule fois. */
data class ManualAlarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val days: Set<Int> = emptySet(),
    val label: String = "",
    val ringtoneUri: String? = null,   // null = sonnerie des réglages
    val enabled: Boolean = true
)

/** Un minuteur. Temps en millisecondes ; endAt = heure de fin (epoch ms) quand il tourne. */
data class TimerItem(
    val id: Int,
    val label: String,
    val durationMs: Long,
    val running: Boolean = false,
    val endAt: Long = 0L,
    val remainingMs: Long = durationMs
) {
    /** Lancé ou en pause (pas remis à zéro). */
    val isActive: Boolean get() = running || remainingMs != durationMs
    fun remaining(now: Long = System.currentTimeMillis()): Long = if (running) (endAt - now).coerceAtLeast(0) else remainingMs
    val displayName: String get() = label.ifBlank { "Minuteur de ${formatDurationName(durationMs)}" }
}

/** Le chronomètre. startAt = moment (epoch ms) du dernier démarrage ; laps = temps total à chaque tour. */
data class Stopwatch(
    val running: Boolean = false,
    val startAt: Long = 0L,
    val accumMs: Long = 0L,
    val laps: List<Long> = emptyList()
) {
    fun elapsed(now: Long = System.currentTimeMillis()): Long = accumMs + if (running) now - startAt else 0L
}

/** « 5 min », « 1 h 30 », « 45 s » */
fun formatDurationName(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return listOfNotNull(
        if (h > 0) "$h h" else null,
        if (m > 0) "$m min" else null,
        if (sec > 0 && h == 0L) "$sec s" else null
    ).joinToString(" ").ifEmpty { "0 s" }
}

/** « 04:59 » ou « 1:04:59 » (arrondi à la seconde supérieure, comme une horloge) */
fun formatCountdown(ms: Long): String {
    val s = (ms + 999) / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

/** « 01:23.45 » ou « 1:01:23.45 » */
fun formatStopwatch(ms: Long): String {
    val cs = (ms / 10) % 100
    val s = ms / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d.%02d".format(h, m, sec, cs) else "%02d:%02d.%02d".format(m, sec, cs)
}
