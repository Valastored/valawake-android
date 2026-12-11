package com.valastor.valawake

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Réglages de ValaWake. */
data class Settings(
    val enabled: Boolean = true,
    val offsets: List<Int> = listOf(120, 90),          // minutes avant le premier cours (2 h et 1 h 30)
    val limitEnabled: Boolean = true,
    val limitMinutes: Int = 12 * 60,                    // pas de réveil si le 1er cours commence à partir de 12:00
    val ignoredSubjects: Set<String> = emptySet(),
    val skippedDays: Set<String> = emptySet(),          // dates « 2026-10-23 » désactivées à la main
    val ringtoneUri: String? = null,                    // null = sonnerie d'alarme par défaut
    val vibrate: Boolean = true,
    val snoozeMinutes: Int = 5,
    val links: List<IcsLink> = emptyList(),
    val lastSync: Long = 0L,
    val theme: Int = 0,                                 // 0 = système, 1 = clair, 2 = sombre
    val manualAlarms: List<ManualAlarm> = emptyList(),  // réveils manuels (comme une horloge normale)
    val timers: List<TimerItem> = emptyList(),
    val stopwatch: Stopwatch = Stopwatch(),
    val timerRingtoneUri: String? = null,               // null = sonnerie d'alarme par défaut
    val followEpiValastor: Boolean = false,             // agendas repris d'EpiValastor
    val epiHidden: Set<String> = emptySet()             // matières masquées dans EpiValastor
) {
    /** Matières sans réveil : celles décochées ici + celles masquées dans EpiValastor. */
    fun isIgnored(title: String) = title in ignoredSubjects || (followEpiValastor && title in epiHidden)
}

/**
 * Stockage : réglages dans les SharedPreferences, cours dans un fichier JSON.
 * Les états sont exposés en StateFlow pour que l'interface se mette à jour toute seule.
 */
class Store private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences("valawake", Context.MODE_PRIVATE)
    private val coursesFile = File(appContext.filesDir, "courses.json")

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private val _courses = MutableStateFlow(loadCourses())
    val courses: StateFlow<List<Course>> = _courses.asStateFlow()

    // ---------- Réglages ----------

    @Synchronized
    fun update(transform: (Settings) -> Settings) {
        val s = transform(_settings.value)
        _settings.value = s
        saveSettings(s)
    }

    fun addLink(name: String, url: String) = update {
        it.copy(links = it.links + IcsLink(UUID.randomUUID().toString(), name.trim(), url.trim()))
    }

    fun removeLink(id: String) {
        val link = _settings.value.links.firstOrNull { it.id == id } ?: return
        update { it.copy(links = it.links.filterNot { l -> l.id == id }) }
        setCourses(_courses.value.filterNot { it.calendar == link.name })
    }

    // ---------- Réveils manuels ----------

    fun upsertManual(alarm: ManualAlarm) = update { s ->
        val others = s.manualAlarms.filterNot { it.id == alarm.id }
        s.copy(manualAlarms = (others + alarm).sortedBy { it.hour * 60 + it.minute })
    }

    fun deleteManual(id: Int) = update { s -> s.copy(manualAlarms = s.manualAlarms.filterNot { it.id == id }) }

    fun nextManualId(): Int = (_settings.value.manualAlarms.maxOfOrNull { it.id } ?: 0) + 1

    private fun loadSettings(): Settings {
        val json = prefs.getString("settings", null) ?: return Settings()
        return try {
            val o = JSONObject(json)
            Settings(
                enabled = o.optBoolean("enabled", true),
                offsets = o.optJSONArray("offsets")?.let { a -> (0 until a.length()).map { a.getInt(it) } } ?: listOf(120, 90),
                limitEnabled = o.optBoolean("limitEnabled", true),
                limitMinutes = o.optInt("limitMinutes", 720),
                ignoredSubjects = o.optJSONArray("ignored")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet(),
                skippedDays = o.optJSONArray("skipped")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet(),
                ringtoneUri = if (o.has("ringtone") && !o.isNull("ringtone")) o.getString("ringtone") else null,
                vibrate = o.optBoolean("vibrate", true),
                snoozeMinutes = o.optInt("snooze", 5),
                links = o.optJSONArray("links")?.let { a ->
                    (0 until a.length()).map { i ->
                        val l = a.getJSONObject(i)
                        IcsLink(l.getString("id"), l.getString("name"), l.getString("url"))
                    }
                } ?: emptyList(),
                lastSync = o.optLong("lastSync", 0L),
                theme = o.optInt("theme", 0),
                manualAlarms = o.optJSONArray("manual")?.let { a ->
                    (0 until a.length()).map { i ->
                        val m = a.getJSONObject(i)
                        ManualAlarm(
                            id = m.getInt("id"),
                            hour = m.getInt("h"),
                            minute = m.getInt("m"),
                            days = m.optJSONArray("days")?.let { d -> (0 until d.length()).map { d.getInt(it) }.toSet() } ?: emptySet(),
                            label = m.optString("label"),
                            ringtoneUri = if (m.has("ringtone") && !m.isNull("ringtone")) m.getString("ringtone") else null,
                            enabled = m.optBoolean("enabled", true)
                        )
                    }
                } ?: emptyList(),
                timers = o.optJSONArray("timers")?.let { a ->
                    (0 until a.length()).map { i ->
                        val t = a.getJSONObject(i)
                        TimerItem(
                            id = t.getInt("id"),
                            label = t.optString("label"),
                            durationMs = t.getLong("dur"),
                            running = t.optBoolean("run"),
                            endAt = t.optLong("end"),
                            remainingMs = t.optLong("rem", t.getLong("dur"))
                        )
                    }
                } ?: emptyList(),
                stopwatch = o.optJSONObject("sw")?.let { w ->
                    Stopwatch(
                        running = w.optBoolean("run"),
                        startAt = w.optLong("start"),
                        accumMs = w.optLong("acc"),
                        laps = w.optJSONArray("laps")?.let { l -> (0 until l.length()).map { l.getLong(it) } } ?: emptyList()
                    )
                } ?: Stopwatch(),
                timerRingtoneUri = if (o.has("timerRingtone") && !o.isNull("timerRingtone")) o.getString("timerRingtone") else null,
                followEpiValastor = o.optBoolean("followEpi", false),
                epiHidden = o.optJSONArray("epiHidden")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            )
        } catch (e: Exception) {
            Settings()
        }
    }

    private fun saveSettings(s: Settings) {
        val o = JSONObject()
            .put("enabled", s.enabled)
            .put("offsets", JSONArray(s.offsets))
            .put("limitEnabled", s.limitEnabled)
            .put("limitMinutes", s.limitMinutes)
            .put("ignored", JSONArray(s.ignoredSubjects.toList()))
            .put("skipped", JSONArray(s.skippedDays.toList()))
            .put("ringtone", s.ringtoneUri ?: JSONObject.NULL)
            .put("vibrate", s.vibrate)
            .put("snooze", s.snoozeMinutes)
            .put("links", JSONArray(s.links.map { JSONObject().put("id", it.id).put("name", it.name).put("url", it.url) }))
            .put("lastSync", s.lastSync)
            .put("theme", s.theme)
            .put("manual", JSONArray(s.manualAlarms.map {
                JSONObject().put("id", it.id).put("h", it.hour).put("m", it.minute)
                    .put("days", JSONArray(it.days.sorted())).put("label", it.label)
                    .put("ringtone", it.ringtoneUri ?: JSONObject.NULL).put("enabled", it.enabled)
            }))
            .put("timers", JSONArray(s.timers.map {
                JSONObject().put("id", it.id).put("label", it.label).put("dur", it.durationMs)
                    .put("run", it.running).put("end", it.endAt).put("rem", it.remainingMs)
            }))
            .put("sw", JSONObject().put("run", s.stopwatch.running).put("start", s.stopwatch.startAt)
                .put("acc", s.stopwatch.accumMs).put("laps", JSONArray(s.stopwatch.laps)))
            .put("timerRingtone", s.timerRingtoneUri ?: JSONObject.NULL)
            .put("followEpi", s.followEpiValastor)
            .put("epiHidden", JSONArray(s.epiHidden.toList()))
        prefs.edit().putString("settings", o.toString()).apply()
    }

    // ---------- Cours ----------

    @Synchronized
    fun setCourses(list: List<Course>) {
        val sorted = list.sortedBy { it.start }
        _courses.value = sorted
        val a = JSONArray()
        sorted.forEach {
            a.put(JSONObject().put("t", it.title).put("l", it.location).put("s", it.start).put("e", it.end).put("c", it.calendar))
        }
        try { coursesFile.writeText(a.toString()) } catch (e: Exception) { e.printStackTrace() }
    }

    private fun loadCourses(): List<Course> = try {
        if (!coursesFile.exists()) emptyList() else {
            val a = JSONArray(coursesFile.readText())
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Course(o.getString("t"), o.optString("l"), o.getLong("s"), o.getLong("e"), o.optString("c"))
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    // ---------- Réveils programmés (pour pouvoir les annuler) ----------

    var scheduledCodes: Set<Int>
        get() = prefs.getStringSet("scheduled", emptySet())!!.mapNotNull { it.toIntOrNull() }.toSet()
        set(v) { prefs.edit().putStringSet("scheduled", v.map { it.toString() }.toSet()).apply() }

    companion object {
        @Volatile private var instance: Store? = null
        fun get(context: Context): Store = instance ?: synchronized(this) {
            instance ?: Store(context).also { instance = it }
        }
    }
}
