package com.valastor.valawake

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle

/**
 * Programme les réveils avec AlarmManager.setAlarmClock : vraie alarme (icône réveil dans la barre d'état,
 * sonne même en mode Économie d'énergie / Doze). Deux sortes de réveils :
 * - automatiques (avant le premier cours), codes = minute du déclenchement
 * - manuels (comme une horloge normale), codes = MANUAL_BASE + id
 */
object AlarmScheduler {
    const val EXTRA_TITLE = "title"
    const val EXTRA_LOCATION = "location"
    const val EXTRA_COURSE_START = "course_start"
    const val EXTRA_OFFSET = "offset"
    const val EXTRA_MANUAL_ID = "manual_id"
    const val EXTRA_RINGTONE = "ringtone"
    const val EXTRA_TIMER_ID = "timer_id"
    private const val TIMER_BASE = 600_000
    private const val SNOOZE_CODE = 999_999
    private const val TEST_CODE = 999_998
    private const val MANUAL_BASE = 400_000
    private const val HORIZON_SECONDS = 8L * 86400 // réveils de cours : les 8 prochains jours

    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
    }

    @Synchronized
    fun reschedule(context: Context) {
        val store = Store.get(context)
        val am = context.getSystemService(AlarmManager::class.java)

        // 1. On annule tout ce qui avait été programmé
        for (code in store.scheduledCodes) am.cancel(pendingIntent(context, code, null))

        val codes = mutableSetOf<Int>()
        fun set(trigger: Long, code: Int, extras: Bundle) {
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(trigger * 1000, showIntent(context)), pendingIntent(context, code, extras))
                codes += code
            } catch (e: SecurityException) {
                e.printStackTrace() // autorisation « alarmes exactes » refusée
            }
        }

        // 2. Réveils des cours
        val now = System.currentTimeMillis() / 1000
        val settings = store.settings.value
        Planner.upcomingAlarms(store.courses.value, settings)
            .filter { it.trigger - now <= HORIZON_SECONDS }
            .forEach { a -> set(a.trigger, (a.trigger / 60).toInt(), courseExtras(a)) }

        // 3. Réveils manuels : prochaine sonnerie de chacun
        for (m in settings.manualAlarms) {
            val trigger = ManualPlanner.nextTrigger(m) ?: continue
            set(trigger, MANUAL_BASE + m.id, manualExtras(m))
        }
        // 4. Fin des minuteurs qui tournent (alarme exacte, sans l'icône réveil de la barre d'état)
        for (t in settings.timers.filter { it.running }) {
            val code = TIMER_BASE + t.id
            val extras = Bundle().apply {
                putString(EXTRA_TITLE, t.displayName)
                putInt(EXTRA_TIMER_ID, t.id)
                settings.timerRingtoneUri?.let { putString(EXTRA_RINGTONE, it) }
            }
            try {
                val at = maxOf(t.endAt, System.currentTimeMillis() + 500)
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pendingIntent(context, code, extras))
                codes += code
            } catch (e: SecurityException) {
                e.printStackTrace()
            }
        }
        store.scheduledCodes = codes
    }

    /** Rappel (snooze) dans X minutes. */
    fun snooze(context: Context, minutes: Int, extras: Bundle) {
        val am = context.getSystemService(AlarmManager::class.java)
        val trigger = System.currentTimeMillis() / 1000 + minutes * 60L
        // Un rappel ne désactive rien : -2 = « réveil manuel » sans id
        val copy = Bundle(extras).apply { if (getInt(EXTRA_MANUAL_ID, -1) >= 0) putInt(EXTRA_MANUAL_ID, -2) }
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(trigger * 1000, showIntent(context)), pendingIntent(context, SNOOZE_CODE, copy))
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    /** Alarme de test dans quelques secondes. */
    fun test(context: Context, seconds: Int = 10) {
        val am = context.getSystemService(AlarmManager::class.java)
        val trigger = System.currentTimeMillis() / 1000 + seconds
        val extras = Bundle().apply {
            putString(EXTRA_TITLE, "Test ValaWake")
            putLong(EXTRA_COURSE_START, trigger + 3600)
        }
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(trigger * 1000, showIntent(context)), pendingIntent(context, TEST_CODE, extras))
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    private fun courseExtras(a: PlannedAlarm) = Bundle().apply {
        putString(EXTRA_TITLE, a.courseTitle)
        putString(EXTRA_LOCATION, a.courseLocation)
        putLong(EXTRA_COURSE_START, a.courseStart)
        putInt(EXTRA_OFFSET, a.offsetMinutes)
    }

    private fun manualExtras(m: ManualAlarm) = Bundle().apply {
        putString(EXTRA_TITLE, m.label.ifBlank { "Réveil" })
        putInt(EXTRA_MANUAL_ID, m.id)
        m.ringtoneUri?.let { putString(EXTRA_RINGTONE, it) }
    }

    private fun showIntent(context: Context) = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun pendingIntent(context: Context, code: Int, extras: Bundle?): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply { extras?.let { putExtras(it) } }
        return PendingIntent.getBroadcast(
            context, code, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
