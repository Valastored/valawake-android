package com.valastor.valawake

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings as AndroidSettings
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.format.DateTimeFormatter

/** Ce qui est en train de sonner (affiché par AlarmActivity et par l'app). */
data class RingInfo(val title: String, val location: String, val courseStart: Long, val manual: Boolean, val timerId: Int = -1)

/**
 * Fait sonner le réveil : son en boucle (canal « alarme »), vibration, notification plein écran
 * qui ouvre AlarmActivity, boutons Arrêter / Rappel. S'arrête tout seul au bout de 10 minutes.
 */
class AlarmService : Service() {

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var extras = Bundle()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RING -> ring(intent)
            ACTION_STOP -> stopAlarm()
            ACTION_SNOOZE -> {
                val info = _ringing.value
                if (info != null && info.timerId >= 0) {
                    ClockManager.restartOneMinute(this, info.timerId) // minuteur : +1 min
                } else if (info != null) {
                    AlarmScheduler.snooze(this, Store.get(this).settings.value.snoozeMinutes, extras)
                }
                stopAlarm()
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun ring(intent: Intent) {
        extras = intent.extras?.let { Bundle(it) } ?: Bundle()
        val manualId = extras.getInt(AlarmScheduler.EXTRA_MANUAL_ID, -1)
        val info = RingInfo(
            title = extras.getString(AlarmScheduler.EXTRA_TITLE) ?: "Réveil",
            location = extras.getString(AlarmScheduler.EXTRA_LOCATION) ?: "",
            courseStart = extras.getLong(AlarmScheduler.EXTRA_COURSE_START, 0L),
            manual = manualId != -1,
            timerId = extras.getInt(AlarmScheduler.EXTRA_TIMER_ID, -1)
        )
        _ringing.value = info

        val notification = buildNotification(info)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        val pm = getSystemService(PowerManager::class.java)
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ValaWake:alarm").apply { acquire(10 * 60 * 1000L) }

        startSound(extras.getString(AlarmScheduler.EXTRA_RINGTONE))
        startVibration()

        // Ouvre l'écran de réveil. Téléphone déverrouillé : Android ne l'autorise que si
        // « Afficher par-dessus les autres applis » est accordé ; sinon la notification prend le relais.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || AndroidSettings.canDrawOverlays(this)) {
            try {
                startActivity(Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) { }
        }

        // Réveil manuel « une fois » : il se désactive après avoir sonné
        if (manualId >= 0) {
            val store = Store.get(this)
            val alarm = store.settings.value.manualAlarms.firstOrNull { it.id == manualId }
            if (alarm != null && alarm.days.isEmpty()) store.upsertManual(alarm.copy(enabled = false))
        }

        // Minuteur terminé : il revient à sa durée de départ
        if (info.timerId >= 0) ClockManager.onTimerFired(this, info.timerId)

        // Arrêt automatique au bout de 10 minutes
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ stopAlarm() }, 10 * 60 * 1000L)

        // Les réveils suivants restent programmés
        Thread { AlarmScheduler.reschedule(applicationContext) }.start()
    }

    private fun startSound(alarmRingtone: String?) {
        stopSound()
        val settings = Store.get(this).settings.value
        val candidates = listOfNotNull(
            alarmRingtone?.let { Uri.parse(it) },
            settings.ringtoneUri?.let { Uri.parse(it) },
            RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        )
        // Si une sonnerie a été supprimée du téléphone, on passe à la suivante
        for (uri in candidates) {
            try {
                player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(this@AlarmService, uri)
                    isLooping = true
                    prepare()
                    start()
                }
                return
            } catch (e: Exception) {
                player?.release()
                player = null
            }
        }
    }

    private fun startVibration() {
        if (!Store.get(this).settings.value.vibrate) return
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0))
    }

    private fun stopSound() {
        player?.run { try { stop() } catch (_: Exception) {}; release() }
        player = null
    }

    private fun stopAlarm() {
        handler.removeCallbacksAndMessages(null)
        stopSound()
        vibrator?.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        _ringing.value = null // ferme AlarmActivity et l'écran de réveil de l'app
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopSound()
        vibrator?.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        _ringing.value = null
        super.onDestroy()
    }

    private fun buildNotification(info: RingInfo): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.deleteNotificationChannel(OLD_CHANNEL)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Réveils qui sonnent", NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(null, null) // le son est joué par le service
                    enableVibration(false)
                    setBypassDnd(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
        val fullScreen = PendingIntent.getActivity(
            this, 1, Intent(this, AlarmActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = actionIntent(ACTION_STOP, 2)
        val snooze = actionIntent(ACTION_SNOOZE, 3)
        val snoozeMin = Store.get(this).settings.value.snoozeMinutes
        val text = if (info.courseStart > 0)
            "${info.title} à ${Instant.ofEpochSecond(info.courseStart).atZone(PARIS).format(DateTimeFormatter.ofPattern("HH:mm"))}" +
                (if (info.location.isNotBlank()) " · ${info.location}" else "")
        else info.title

        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(when {
                info.timerId >= 0 -> "⏳ Minuteur terminé"
                info.manual -> "⏰ ${info.title}"
                else -> "⏰ Réveil — cours"
            })
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .setDeleteIntent(stop) // notification balayée = réveil arrêté (sinon plus aucun moyen de l'arrêter)
            .addAction(0, if (info.timerId >= 0) "+1 min" else "Rappel $snoozeMin min", snooze)
            .addAction(0, "Arrêter", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
            .apply { flags = flags or Notification.FLAG_INSISTENT }
    }

    private fun actionIntent(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, AlarmService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    companion object {
        const val ACTION_RING = "com.valastor.valawake.RING"
        const val ACTION_STOP = "com.valastor.valawake.STOP"
        const val ACTION_SNOOZE = "com.valastor.valawake.SNOOZE"
        private const val OLD_CHANNEL = "alarm_channel"
        private const val CHANNEL = "alarm_ringing"
        private const val NOTIF_ID = 42

        private val _ringing = MutableStateFlow<RingInfo?>(null)
        /** Réveil en train de sonner, ou null. */
        val ringing: StateFlow<RingInfo?> = _ringing

        fun send(context: Context, action: String) {
            context.startService(Intent(context, AlarmService::class.java).setAction(action))
        }
    }
}
