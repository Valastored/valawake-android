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
