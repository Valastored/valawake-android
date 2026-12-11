package com.valastor.valawake

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Téléchargement des agendas ICS puis reprogrammation des réveils. */
object Sync {
    private val mutex = Mutex()

    /** @return nombre d'agendas en échec (0 = tout va bien). */
    suspend fun run(context: Context): Int = mutex.withLock {
        withContext(Dispatchers.IO) {
            val store = Store.get(context)
            // Option « EpiValastor » : on reprend ses emplois du temps (agendas activés seulement)
            if (store.settings.value.followEpiValastor) {
                EpiValastorLink.read(context)?.let { epiLinks ->
                    store.update { s ->
                        val kept = epiLinks.map { (name, url) ->
                            s.links.firstOrNull { it.url == url }?.copy(name = name) ?: IcsLink(java.util.UUID.randomUUID().toString(), name, url)
                        }
                        s.copy(links = kept)
                    }
                    // Cours des agendas retirés d'EpiValastor : oubliés
                    val names = epiLinks.map { it.first }.toSet()
                    store.setCourses(store.courses.value.filter { it.calendar in names })
                }
                EpiValastorLink.readHidden(context)?.let { hidden -> store.update { it.copy(epiHidden = hidden) } }
            }
            val links = store.settings.value.links
            var failures = 0
            val fresh = mutableListOf<Course>()
            val keepOld = mutableSetOf<String>()

            for (link in links) {
                try {
                    val text = download(link.url.replace("webcal://", "https://"))
                    if (!text.contains("BEGIN:VCALENDAR")) throw IllegalStateException("pas un fichier ICS")
                    fresh += IcsParser.parse(text, link.name)
                } catch (e: Exception) {
                    e.printStackTrace()
                    failures++
                    keepOld += link.name // pas de réseau : on garde les cours déjà connus
                }
            }

            val old = store.courses.value.filter { it.calendar in keepOld }
            store.setCourses(fresh + old)
            if (links.isEmpty() || failures < links.size) {
                store.update { it.copy(lastSync = System.currentTimeMillis() / 1000) }
            }
            AlarmScheduler.reschedule(context)
            failures
        }
    }

    private fun download(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Synchro automatique toutes les 6 h (pour attraper les changements avant le réveil). */
    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork("valawake_sync", ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val failures = Sync.run(applicationContext)
        return if (failures == 0 || runAttemptCount >= 2) Result.success() else Result.retry()
    }
}
