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
