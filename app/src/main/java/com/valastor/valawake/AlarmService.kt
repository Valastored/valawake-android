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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Fait sonner le réveil : son en boucle (canal « alarme »), vibration, notification plein écran
 * qui ouvre AlarmActivity, boutons Arrêter / Rappel. S'arrête tout seul au bout de 10 minutes.
 */
class AlarmService : Service() {

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var title = ""
    private var location = ""
    private var courseStart = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RING -> ring(intent)
            ACTION_STOP -> stopAlarm()
            ACTION_SNOOZE -> {
                val minutes = Store.get(this).settings.value.snoozeMinutes
                AlarmScheduler.snooze(this, minutes, title, location, courseStart)
                stopAlarm()
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun ring(intent: Intent) {
        title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: "Réveil"
        location = intent.getStringExtra(AlarmScheduler.EXTRA_LOCATION) ?: ""
        courseStart = intent.getLongExtra(AlarmScheduler.EXTRA_COURSE_START, 0L)

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ValaWake:alarm").apply { acquire(10 * 60 * 1000L) }

        startSound()
        startVibration()

        // Ouvre l'écran de réveil (si Android l'autorise ; sinon la notification plein écran s'en charge)
        try {
            startActivity(alarmActivityIntent(this, title, location, courseStart).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { /* lancement en arrière-plan refusé : la notification prend le relais */ }

        // Arrêt automatique au bout de 10 minutes
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ stopAlarm() }, 10 * 60 * 1000L)

        // Les réveils suivants restent programmés
        Thread { AlarmScheduler.reschedule(applicationContext) }.start()
    }

    private fun startSound() {
        stopSound()
        val settings = Store.get(this).settings.value
        val uri: Uri = settings.ringtoneUri?.let { Uri.parse(it) }
            ?: RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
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
        } catch (e: Exception) {
            e.printStackTrace()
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
        sendBroadcast(Intent(ACTION_FINISHED).setPackage(packageName)) // ferme AlarmActivity
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopSound()
        vibrator?.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Réveils", NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(null, null) // le son est joué par le service
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
        val fullScreen = PendingIntent.getActivity(
            this, 1, alarmActivityIntent(this, title, location, courseStart),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, AlarmService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val snooze = PendingIntent.getService(
            this, 3, Intent(this, AlarmService::class.java).setAction(ACTION_SNOOZE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val snoozeMin = Store.get(this).settings.value.snoozeMinutes
        val courseText = if (courseStart > 0)
            "$title à ${Instant.ofEpochSecond(courseStart).atZone(PARIS).format(DateTimeFormatter.ofPattern("HH:mm"))}" +
                (if (location.isNotBlank()) " · $location" else "")
        else title

        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("⏰ Réveil — cours")
            .setContentText(courseText)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .addAction(0, "Rappel $snoozeMin min", snooze)
            .addAction(0, "Arrêter", stop)
            .build()
    }

    companion object {
        const val ACTION_RING = "com.valastor.valawake.RING"
        const val ACTION_STOP = "com.valastor.valawake.STOP"
        const val ACTION_SNOOZE = "com.valastor.valawake.SNOOZE"
        const val ACTION_FINISHED = "com.valastor.valawake.FINISHED"
        private const val CHANNEL = "alarm_channel"
        private const val NOTIF_ID = 42

        fun alarmActivityIntent(context: Context, title: String, location: String, courseStart: Long) =
            Intent(context, AlarmActivity::class.java).apply {
                putExtra(AlarmScheduler.EXTRA_TITLE, title)
                putExtra(AlarmScheduler.EXTRA_LOCATION, location)
                putExtra(AlarmScheduler.EXTRA_COURSE_START, courseStart)
            }
    }
}
