package com.valastor.valawake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** L'heure du réveil est arrivée : on lance le service qui sonne. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_RING
            putExtras(intent)
        }
        ContextCompat.startForegroundService(context, service)
    }
}

/** EpiValastor signale un changement (agenda, matière masquée) : on se resynchronise si on le suit. */
class EpiChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        if (!Store.get(app).settings.value.followEpiValastor) return
        val pending = goAsync()
        Thread {
            try {
                kotlinx.coroutines.runBlocking { Sync.run(app) }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/** Redémarrage du téléphone, mise à jour, changement d'heure : on reprogramme tout. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                AlarmScheduler.reschedule(context.applicationContext)
                Sync.schedulePeriodic(context.applicationContext)
                ClockNotifier.refresh(context.applicationContext)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
