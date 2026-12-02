package com.valastor.valawake

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

/** Toutes les actions sur les minuteurs et le chronomètre (depuis l'app, les notifications ou le réveil). */
object ClockManager {

    private fun change(context: Context, t: (Settings) -> Settings) {
        Store.get(context).update(t)
        AlarmScheduler.reschedule(context)   // programme la fin des minuteurs qui tournent
        ClockNotifier.refresh(context)
    }

    private fun Settings.withTimer(id: Int, f: (TimerItem) -> TimerItem?) =
        copy(timers = timers.mapNotNull { if (it.id == id) f(it) else it })

    // ---------- Minuteurs ----------

    /** Crée un minuteur et le lance tout de suite. */
    fun createTimer(context: Context, durationMs: Long, label: String) {
        val now = System.currentTimeMillis()
        change(context) { s ->
            val id = (s.timers.maxOfOrNull { it.id } ?: 0) + 1
            s.copy(timers = s.timers + TimerItem(id, label.trim(), durationMs, running = true, endAt = now + durationMs, remainingMs = durationMs))
        }
    }

    fun start(context: Context, id: Int) = change(context) { s ->
        s.withTimer(id) { t ->
            val rem = if (t.remainingMs <= 0) t.durationMs else t.remainingMs
            t.copy(running = true, endAt = System.currentTimeMillis() + rem)
        }
    }

    fun pause(context: Context, id: Int) = change(context) { s ->
        s.withTimer(id) { t -> if (!t.running) t else t.copy(running = false, remainingMs = t.remaining()) }
    }

    fun reset(context: Context, id: Int) = change(context) { s ->
        s.withTimer(id) { t -> t.copy(running = false, endAt = 0, remainingMs = t.durationMs) }
    }

    fun addMinute(context: Context, id: Int) = change(context) { s ->
        s.withTimer(id) { t ->
            if (t.running) t.copy(endAt = t.endAt + 60_000) else t.copy(remainingMs = t.remainingMs + 60_000)
        }
    }

    fun delete(context: Context, id: Int) = change(context) { s -> s.withTimer(id) { null } }

    /** Le minuteur vient de sonner : il revient à sa durée de départ. */
    fun onTimerFired(context: Context, id: Int) = reset(context, id)

    /** « +1 min » sur l'écran qui sonne : relance une minute. */
    fun restartOneMinute(context: Context, id: Int) = change(context) { s ->
        s.withTimer(id) { t -> t.copy(running = true, endAt = System.currentTimeMillis() + 60_000, remainingMs = 60_000) }
    }

    // ---------- Chronomètre ----------

    fun swStart(context: Context) = change(context) { s ->
        if (s.stopwatch.running) s else s.copy(stopwatch = s.stopwatch.copy(running = true, startAt = System.currentTimeMillis()))
    }

    fun swPause(context: Context) = change(context) { s ->
        val w = s.stopwatch
        if (!w.running) s else s.copy(stopwatch = w.copy(running = false, accumMs = w.elapsed()))
    }

    fun swLap(context: Context) = change(context) { s ->
        val w = s.stopwatch
        if (!w.running) s else s.copy(stopwatch = w.copy(laps = w.laps + w.elapsed()))
    }

    fun swReset(context: Context) = change(context) { s -> s.copy(stopwatch = Stopwatch()) }
}

/** Notifications « en cours » : temps restant des minuteurs et chronomètre, avec boutons. */
object ClockNotifier {
    private const val CHANNEL = "clock_running"
    private const val TIMER_BASE = 1000
    private const val SW_ID = 2000

    fun refresh(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Minuteurs et chronomètre", NotificationManager.IMPORTANCE_LOW))
        }
        val s = Store.get(context).settings.value
        val now = System.currentTimeMillis()

        // On retire les notifications des minuteurs qui ne tournent plus
        val activeIds = s.timers.filter { it.isActive }.map { TIMER_BASE + it.id }.toSet()
        for (n in nm.activeNotifications) {
            if (n.id in TIMER_BASE until SW_ID && n.id !in activeIds) nm.cancel(n.id)
        }

        for (t in s.timers.filter { it.isActive }) {
            val b = base(context, t.displayName)
            if (t.running) {
                b.setContentText("Se termine à ${java.time.Instant.ofEpochMilli(t.endAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0)}")
                    .setUsesChronometer(true).setChronometerCountDown(true).setWhen(t.endAt).setShowWhen(true)
                    .addAction(0, "Pause", action(context, ACTION_TIMER_PAUSE, t.id))
            } else {
                b.setContentText("En pause · ${formatCountdown(t.remaining(now))}")
                    .addAction(0, "Reprendre", action(context, ACTION_TIMER_RESUME, t.id))
            }
            b.addAction(0, "+1 min", action(context, ACTION_TIMER_ADD, t.id))
            b.addAction(0, "Arrêter", action(context, ACTION_TIMER_RESET, t.id))
            safeNotify(nm, TIMER_BASE + t.id, b)
        }

        val w = s.stopwatch
        if (w.running || w.accumMs > 0) {
            val b = base(context, "Chronomètre")
            if (w.running) {
                b.setUsesChronometer(true).setWhen(now - w.elapsed(now)).setShowWhen(true)
                    .setContentText(if (w.laps.isEmpty()) "En cours" else "Tour ${w.laps.size + 1}")
                    .addAction(0, "Pause", action(context, ACTION_SW_PAUSE, 0))
                    .addAction(0, "Tour", action(context, ACTION_SW_LAP, 0))
            } else {
                b.setContentText("En pause · ${formatStopwatch(w.elapsed(now))}")
                    .addAction(0, "Reprendre", action(context, ACTION_SW_RESUME, 0))
                    .addAction(0, "Réinitialiser", action(context, ACTION_SW_RESET, 0))
            }
            safeNotify(nm, SW_ID, b)
        } else {
            nm.cancel(SW_ID)
        }
    }

    private fun base(context: Context, title: String) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
        .setContentTitle(title)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
        .setContentIntent(
            PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        )

    private fun safeNotify(nm: NotificationManager, id: Int, b: NotificationCompat.Builder) {
        try { nm.notify(id, b.build()) } catch (e: SecurityException) { /* notifications refusées */ }
    }

    private fun action(context: Context, action: String, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context, action.hashCode() * 31 + id,
        Intent(context, ClockActionReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    const val EXTRA_ID = "id"
    const val ACTION_TIMER_PAUSE = "com.valastor.valawake.TIMER_PAUSE"
    const val ACTION_TIMER_RESUME = "com.valastor.valawake.TIMER_RESUME"
    const val ACTION_TIMER_ADD = "com.valastor.valawake.TIMER_ADD"
    const val ACTION_TIMER_RESET = "com.valastor.valawake.TIMER_RESET"
    const val ACTION_SW_PAUSE = "com.valastor.valawake.SW_PAUSE"
    const val ACTION_SW_RESUME = "com.valastor.valawake.SW_RESUME"
    const val ACTION_SW_LAP = "com.valastor.valawake.SW_LAP"
    const val ACTION_SW_RESET = "com.valastor.valawake.SW_RESET"
}

/** Boutons des notifications des minuteurs et du chronomètre. */
class ClockActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(ClockNotifier.EXTRA_ID, 0)
        when (intent.action) {
            ClockNotifier.ACTION_TIMER_PAUSE -> ClockManager.pause(context, id)
            ClockNotifier.ACTION_TIMER_RESUME -> ClockManager.start(context, id)
            ClockNotifier.ACTION_TIMER_ADD -> ClockManager.addMinute(context, id)
            ClockNotifier.ACTION_TIMER_RESET -> ClockManager.reset(context, id)
            ClockNotifier.ACTION_SW_PAUSE -> ClockManager.swPause(context)
            ClockNotifier.ACTION_SW_RESUME -> ClockManager.swStart(context)
            ClockNotifier.ACTION_SW_LAP -> ClockManager.swLap(context)
            ClockNotifier.ACTION_SW_RESET -> ClockManager.swReset(context)
        }
    }
}
