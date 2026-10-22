package com.valastor.valawake

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Programme les réveils avec AlarmManager.setAlarmClock : vraie alarme (icône réveil dans la barre d'état,
 * sonne même en mode Économie d'énergie / Doze).
 */
object AlarmScheduler {
    const val EXTRA_TITLE = "title"
    const val EXTRA_LOCATION = "location"
    const val EXTRA_COURSE_START = "course_start"
    const val EXTRA_OFFSET = "offset"
    private const val SNOOZE_CODE = 999_999
    private const val HORIZON_SECONDS = 8L * 86400 // on programme les 8 prochains jours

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

        // 2. On reprogramme les réveils à venir
        val now = System.currentTimeMillis() / 1000
        val alarms = Planner.upcomingAlarms(store.courses.value, store.settings.value)
            .filter { it.trigger - now <= HORIZON_SECONDS }
        val codes = mutableSetOf<Int>()
        for (a in alarms) {
            val code = (a.trigger / 60).toInt() // une alarme par minute maximum
            val pi = pendingIntent(context, code, a)
            val show = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(a.trigger * 1000, show), pi)
                codes += code
            } catch (e: SecurityException) {
                e.printStackTrace() // autorisation « alarmes exactes » refusée
            }
        }
        store.scheduledCodes = codes
    }

    /** Rappel (snooze) dans X minutes. */
    fun snooze(context: Context, minutes: Int, title: String, location: String, courseStart: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val trigger = System.currentTimeMillis() / 1000 + minutes * 60L
        val alarm = PlannedAlarm(trigger, -minutes, title, courseStart, location)
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(trigger * 1000, show), pendingIntent(context, SNOOZE_CODE, alarm))
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    /** Alarme de test dans quelques secondes. */
    fun test(context: Context, seconds: Int = 10) {
        val am = context.getSystemService(AlarmManager::class.java)
        val trigger = System.currentTimeMillis() / 1000 + seconds
        val alarm = PlannedAlarm(trigger, 0, "Test ValaWake", trigger + 3600, "")
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(trigger * 1000, show), pendingIntent(context, SNOOZE_CODE - 1, alarm))
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    private fun pendingIntent(context: Context, code: Int, alarm: PlannedAlarm?): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            if (alarm != null) {
                putExtra(EXTRA_TITLE, alarm.courseTitle)
                putExtra(EXTRA_LOCATION, alarm.courseLocation)
                putExtra(EXTRA_COURSE_START, alarm.courseStart)
                putExtra(EXTRA_OFFSET, alarm.offsetMinutes)
            }
        }
        return PendingIntent.getBroadcast(
            context, code, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
