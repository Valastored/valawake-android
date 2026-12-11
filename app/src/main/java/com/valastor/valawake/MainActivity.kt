package com.valastor.valawake

import android.Manifest
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val Purple = Color(0xFF7B1FA2)
private val FR = Locale.FRENCH
private val HM = DateTimeFormatter.ofPattern("HH:mm")

fun formatOffset(min: Int): String {
    val h = min / 60; val m = min % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h ${"%02d".format(m)}"
    }
}

fun formatClock(min: Int) = "%02d:%02d".format(min / 60, min % 60)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Sync.schedulePeriodic(this)
        setContent {
            val theme by Store.get(this).settings.collectAsState()
            val dark = when (theme.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            val scheme = if (dark) darkColorScheme(primary = Color(0xFFCE93D8), secondary = Color(0xFFFFB74D))
            else lightColorScheme(primary = Purple, secondary = Color(0xFFF57C00))
            // Icônes de la barre d'état lisibles selon le thème choisi
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialTheme(colorScheme = scheme) { App() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val context = LocalContext.current
    val store = remember { Store.get(context) }
    val settings by store.settings.collectAsState()
    val courses by store.courses.collectAsState()
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var showIgnored by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ClockNotifier.refresh(context) }
    var syncing by remember { mutableStateOf(false) }

    fun refresh(showToast: Boolean) {
        if (syncing) return
        syncing = true
        scope.launch {
            val failures = Sync.run(context)
            syncing = false
            if (showToast) Toast.makeText(
                context,
                if (failures == 0) "Agendas à jour" else "$failures agenda(s) injoignable(s)",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // Synchro à l'ouverture
    LaunchedEffect(Unit) { if (settings.links.isNotEmpty() || settings.followEpiValastor) refresh(false) else AlarmScheduler.reschedule(context) }

    // Demande l'autorisation des notifications (Android 13+)
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Ça sonne pendant qu'on ouvre l'app : écran pour arrêter, quoi qu'il arrive
    val ringing by AlarmService.ringing.collectAsState()
    ringing?.let { info ->
        RingingScreen(info, settings.snoozeMinutes) { action -> AlarmService.send(context, action) }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ValaWake", fontWeight = FontWeight.Bold) },
                actions = {
                    if (syncing) CircularProgressIndicator(Modifier.size(24.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = { refresh(true) }) { Icon(Icons.Default.Refresh, "Actualiser") }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.School, null) }, label = { Text("Cours") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Alarm, null) }, label = { Text("Réveils") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.HourglassBottom, null) }, label = { Text("Minuteurs") })
                NavigationBarItem(tab == 3, { tab = 3 }, { Icon(Icons.Default.Timer, null) }, label = { Text("Chrono") })
                NavigationBarItem(tab == 4, { tab = 4 }, { Icon(Icons.Default.Settings, null) }, label = { Text("Réglages") })
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> if (showIgnored) {
                    Column {
                        TextButton(onClick = { showIgnored = false }, modifier = Modifier.padding(start = 8.dp)) {
                            Icon(Icons.Default.ArrowBack, null); Spacer(Modifier.width(6.dp)); Text("Retour aux réveils des cours")
                        }
                        IgnoredTab(store, settings, courses)
                    }
                } else AlarmsTab(store, settings, courses, openIgnored = { showIgnored = true }) { tab = 4 }
                1 -> ManualTab(store, settings) { tab = 4 }
                2 -> TimersTab(store, settings)
                3 -> StopwatchTab(settings)
                else -> SettingsTab(store, settings) { refresh(true) }
            }
        }
    }
}

/** Applique un changement de réglage puis reprogramme les réveils. */
private fun Store.change(context: android.content.Context, t: (Settings) -> Settings) {
    update(t)
    AlarmScheduler.reschedule(context)
}

// ===================== Onglet Réveils =====================

@Composable
fun AlarmsTab(store: Store, settings: Settings, courses: List<Course>, openIgnored: () -> Unit, openSettings: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now = System.currentTimeMillis() / 1000 } }
    val plans = remember(courses, settings, now) { Planner.plan(courses, settings, now) }
    val next = plans.flatMap { it.alarms }.minByOrNull { it.trigger }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { MissingPermissionsBanner(openSettings) }
        item {
            OutlinedButton(onClick = openIgnored, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.VisibilityOff, null); Spacer(Modifier.width(8.dp))
                val ignoredCount = (settings.ignoredSubjects + if (settings.followEpiValastor) settings.epiHidden else emptySet()).size
                Text("Cours ignorés" + if (ignoredCount > 0) " ($ignoredCount)" else "")
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Réveils automatiques", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        Switch(settings.enabled, { v -> store.change(context) { it.copy(enabled = v) } })
                    }
                    Spacer(Modifier.height(8.dp))
                    when {
                        settings.links.isEmpty() -> {
                            Text("Ajoute ton lien ICS pour commencer.")
                            TextButton(onClick = openSettings) { Text("Ajouter un agenda") }
                        }
                        !settings.enabled -> Text("ValaWake est désactivé.")
                        next == null -> Text("Aucun réveil prévu dans les 14 prochains jours.")
                        else -> {
                            val t = Instant.ofEpochSecond(next.trigger).atZone(PARIS)
                            val left = (next.trigger - now) / 60
                            Text("Prochain réveil", style = MaterialTheme.typography.labelLarge)
                            Text(t.format(HM), fontSize = 44.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "${dayLabel(t.toLocalDate())} · dans " +
                                    (if (left >= 1440) "${left / 1440} j ${(left % 1440) / 60} h" else "${left / 60} h ${"%02d".format(left % 60)}")
                            )
                            Text(
                                "${next.courseTitle} à ${Instant.ofEpochSecond(next.courseStart).atZone(PARIS).format(HM)}",
                                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        if (settings.lastSync > 0) item {
            Text(
                "Dernière synchro : " + Instant.ofEpochSecond(settings.lastSync).atZone(PARIS)
                    .format(DateTimeFormatter.ofPattern("EEE d MMM HH:mm", FR)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(plans, key = { it.date.toString() }) { plan -> DayRow(store, settings, plan) }
    }
}

fun dayLabel(d: LocalDate): String {
    val today = LocalDate.now(PARIS)
    return when (d) {
        today -> "Aujourd'hui"
        today.plusDays(1) -> "Demain"
        else -> d.dayOfWeek.getDisplayName(TextStyle.FULL, FR).replaceFirstChar { it.uppercase() } +
            " " + d.format(DateTimeFormatter.ofPattern("d MMM", FR))
    }
}

@Composable
fun DayRow(store: Store, settings: Settings, plan: DayPlan) {
    val context = LocalContext.current
    val key = plan.date.toString()
    val skipped = key in settings.skippedDays
    val canToggle = plan.firstCourse != null && plan.status != DayStatus.TOO_LATE && plan.status != DayStatus.DISABLED
    val dim = plan.status != DayStatus.ALARMS

    Card(colors = CardDefaults.cardColors(
        containerColor = if (dim) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant
    )) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(dayLabel(plan.date), fontWeight = FontWeight.SemiBold)
                plan.firstCourse?.let {
                    Text(
                        "1er cours ${it.zoned.format(HM)} · ${it.title}",
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                val statusText = when (plan.status) {
                    DayStatus.ALARMS -> "⏰ " + plan.alarms.joinToString("  ·  ") {
                        Instant.ofEpochSecond(it.trigger).atZone(PARIS).format(HM)
                    }
                    DayStatus.NO_COURSE -> "Pas de cours"
                    DayStatus.TOO_LATE -> "Cours après ${formatClock(settings.limitMinutes)} — pas de réveil"
                    DayStatus.SKIPPED -> "Réveils désactivés pour ce jour"
                    DayStatus.PASSED -> "Réveils passés"
                    DayStatus.DISABLED -> "—"
                }
                Text(
                    statusText,
                    color = if (plan.status == DayStatus.ALARMS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (plan.status == DayStatus.ALARMS) FontWeight.Bold else FontWeight.Normal
                )
            }
            if (canToggle) {
                Switch(!skipped, { on ->
                    store.change(context) {
                        it.copy(skippedDays = if (on) it.skippedDays - key else it.skippedDays + key)
                    }
                })
            }
        }
    }
}

// ===================== Onglet Cours ignorés =====================

@Composable
fun IgnoredTab(store: Store, settings: Settings, courses: List<Course>) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val subjects = remember(courses) {
        courses.filterNot { it.isHoliday }.map { it.title }.distinct().sortedBy { it.lowercase() }
    }
    val shown = subjects.filter { query.isBlank() || it.contains(query, ignoreCase = true) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(
            "Décoche les cours pour lesquels tu ne veux pas être réveillé : ValaWake prendra le cours suivant de la journée. " +
                "Les fériés et vacances sont ignorés automatiquement.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp)
        )
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(),
            placeholder = { Text("Rechercher un cours") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true
        )
        if (subjects.isEmpty()) {
            Text("Aucun cours chargé. Ajoute un agenda dans Réglages.", Modifier.padding(top = 24.dp))
        }
        LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it }) { title ->
                val ignored = title in settings.ignoredSubjects
                val hiddenInEpi = settings.followEpiValastor && title in settings.epiHidden
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !hiddenInEpi) {
                        store.change(context) {
                            it.copy(ignoredSubjects = if (ignored) it.ignoredSubjects - title else it.ignoredSubjects + title)
                        }
                    }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(!ignored && !hiddenInEpi, null, enabled = !hiddenInEpi)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            title,
                            color = if (ignored || hiddenInEpi) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface
                        )
                        if (hiddenInEpi) Text("Masquée dans EpiValastor", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

// ===================== Onglet Réglages =====================

@Composable
fun SectionTitle(text: String) {
    Text(text, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
}

@Composable
fun SettingRow(title: String, subtitle: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

@Composable
fun SettingsTab(store: Store, settings: Settings, onRefresh: () -> Unit) {
    val context = LocalContext.current
    var showOffsetDialog by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }

    val ringtoneLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        @Suppress("DEPRECATION")
        val uri: Uri? = res.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (res.resultCode == android.app.Activity.RESULT_OK) store.update { it.copy(ringtoneUri = uri?.toString()) }
    }

    val timerRingtoneLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        @Suppress("DEPRECATION")
        val uri: Uri? = res.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (res.resultCode == android.app.Activity.RESULT_OK) store.update { it.copy(timerRingtoneUri = uri?.toString()) }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp)) {

        // ----- Apparence -----
        SectionTitle("Apparence")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Système", 1 to "Clair", 2 to "Sombre").forEach { (v, label) ->
                FilterChip(
                    settings.theme == v, { store.update { it.copy(theme = v) } },
                    label = { Text(label) },
                    leadingIcon = {
                        Icon(
                            when (v) { 1 -> Icons.Default.LightMode; 2 -> Icons.Default.DarkMode; else -> Icons.Default.BrightnessAuto },
                            null, Modifier.size(18.dp)
                        )
                    }
                )
            }
        }

        // ----- Réveils -----
        SectionTitle("Réveils avant le premier cours")
        settings.offsets.sortedDescending().forEach { off ->
            SettingRow("${formatOffset(off)} avant") {
                IconButton(
                    onClick = { store.change(context) { it.copy(offsets = it.offsets - off) } },
                    enabled = settings.offsets.size > 1
                ) { Icon(Icons.Default.Delete, "Supprimer") }
            }
        }
        OutlinedButton(onClick = { showOffsetDialog = true }) {
            Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Ajouter un réveil")
        }

        SectionTitle("Cours tardifs")
        SettingRow("Pas de réveil si le 1er cours est tardif", "Aucune alarme si le premier cours commence à partir de ${formatClock(settings.limitMinutes)}") {
            Switch(settings.limitEnabled, { v -> store.change(context) { it.copy(limitEnabled = v) } })
        }
        if (settings.limitEnabled) {
            SettingRow("Heure limite", formatClock(settings.limitMinutes), onClick = {
                TimePickerDialog(context, { _, h, m ->
                    store.change(context) { it.copy(limitMinutes = h * 60 + m) }
                }, settings.limitMinutes / 60, settings.limitMinutes % 60, true).show()
            }) { Icon(Icons.Default.Schedule, null) }
        }

        // ----- Son -----
        SectionTitle("Sonnerie")
        val ringtoneName = remember(settings.ringtoneUri) { ringtoneTitle(context, settings.ringtoneUri) ?: "Alarme par défaut" }
        SettingRow("Son du réveil", ringtoneName, onClick = {
            val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Son du réveil")
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, settings.ringtoneUri?.let { Uri.parse(it) })
            }
            ringtoneLauncher.launch(i)
        }) { Icon(Icons.Default.MusicNote, null) }
        val timerRingName = remember(settings.timerRingtoneUri) { ringtoneTitle(context, settings.timerRingtoneUri) ?: "Alarme par défaut" }
        SettingRow("Son des minuteurs", timerRingName, onClick = {
            timerRingtoneLauncher.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Son des minuteurs")
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, settings.timerRingtoneUri?.let { Uri.parse(it) })
            })
        }) { Icon(Icons.Default.HourglassBottom, null) }
        SettingRow("Vibration") { Switch(settings.vibrate, { v -> store.update { it.copy(vibrate = v) } }) }
        Text("Rappel (snooze)", Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 10, 15).forEach { m ->
                FilterChip(settings.snoozeMinutes == m, { store.update { it.copy(snoozeMinutes = m) } }, label = { Text("$m min") })
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            AlarmScheduler.test(context, 10)
            Toast.makeText(context, "Le réveil de test sonne dans 10 secondes — tu peux verrouiller l'écran", Toast.LENGTH_LONG).show()
        }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Tester l'alarme") }

        // ----- Agendas -----
        // ----- EpiValastor -----
        SectionTitle("EpiValastor")
        val epiInstalled = remember { EpiValastorLink.isInstalled(context) }
        SettingRow(
            "Synchroniser avec EpiValastor",
            if (!epiInstalled) "EpiValastor n'est pas installée sur ce téléphone"
            else "Les réveils suivent les emplois du temps activés dans EpiValastor"
        ) {
            Switch(settings.followEpiValastor, { on ->
                store.update { it.copy(followEpiValastor = on) }
                if (on) onRefresh()
            }, enabled = epiInstalled || settings.followEpiValastor)
        }

        SectionTitle("Agendas (liens ICS)")
        if (settings.links.isEmpty()) Text("Aucun agenda.", style = MaterialTheme.typography.bodySmall)
        settings.links.forEach { link ->
            SettingRow(link.name, link.url.take(48) + if (link.url.length > 48) "…" else "") {
                // Agendas repris d'EpiValastor : on les gère dans EpiValastor
                if (!settings.followEpiValastor) {
                    IconButton(onClick = { store.removeLink(link.id); AlarmScheduler.reschedule(context) }) {
                        Icon(Icons.Default.Delete, "Supprimer")
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!settings.followEpiValastor) {
                OutlinedButton(onClick = { showLinkDialog = true }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Ajouter") }
            }
            if (settings.links.isNotEmpty() || settings.followEpiValastor) OutlinedButton(onClick = onRefresh) { Text("Actualiser") }
        }
        Text(
            if (settings.followEpiValastor) "Pour ajouter ou retirer un emploi du temps, fais-le dans EpiValastor."
            else "Sur Zeus : « Générer un lien ICS », choisis Group, sélectionne tes groupes un par un, puis copie le lien ici.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)
        )

        // ----- Autorisations -----
        SectionTitle("Fiabilité")
        PermissionRows()

        Spacer(Modifier.height(24.dp))
        Text("ValaWake 1.4 · par valastor", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
    }

    if (showOffsetDialog) OffsetDialog(
        onDismiss = { showOffsetDialog = false },
        onConfirm = { min ->
            showOffsetDialog = false
            if (min > 0) store.change(context) { it.copy(offsets = (it.offsets + min).distinct()) }
        }
    )
    if (showLinkDialog) LinkDialog(
        onDismiss = { showLinkDialog = false },
        onConfirm = { name, url ->
            showLinkDialog = false
            store.addLink(name.ifBlank { "Agenda ${settings.links.size + 1}" }, url)
            onRefresh()
        }
    )
}

@Composable
fun PermissionRows() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    // Re-vérifie quand on revient dans l'app
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }
    val nm = context.getSystemService(NotificationManager::class.java)
    val pm = context.getSystemService(android.os.PowerManager::class.java)
    key(tick) {
        val notifOk = nm.areNotificationsEnabled()
        val fullScreenOk = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
        val exactOk = AlarmScheduler.canScheduleExact(context)
        val overlayOk = AndroidSettings.canDrawOverlays(context)
        val batteryOk = pm.isIgnoringBatteryOptimizations(context.packageName)

        PermRow("Notifications", notifOk) {
            context.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName))
        }
        PermRow("Écran plein écran (réveil sur l'écran verrouillé)", fullScreenOk) {
            if (Build.VERSION.SDK_INT >= 34) context.startActivity(
                Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
            )
        }
        PermRow("Afficher par-dessus les autres applis (écran de réveil quand le téléphone est déverrouillé)", overlayOk) {
            context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
        }
        PermRow("Alarmes exactes", exactOk) {
            if (Build.VERSION.SDK_INT >= 31) context.startActivity(
                Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
            )
        }
        PermRow("Batterie sans restriction (synchro en arrière-plan)", batteryOk, optional = true) {
            context.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}

@Composable
fun PermRow(title: String, ok: Boolean, optional: Boolean = false, onFix: () -> Unit) {
    SettingRow(title, if (ok) "OK" else if (optional) "Recommandé" else "À autoriser", onClick = if (ok) null else onFix) {
        Icon(
            if (ok) Icons.Default.CheckCircle else Icons.Default.Warning, null,
            tint = if (ok) Color(0xFF43A047) else if (optional) Color(0xFFFFA000) else Color(0xFFE53935)
        )
    }
}

@Composable
fun OffsetDialog(onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var hours by remember { mutableStateOf("1") }
    var minutes by remember { mutableStateOf("0") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nouveau réveil") },
        text = {
            Column {
                Text("Combien de temps avant le premier cours ?")
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(hours, { hours = it.filter(Char::isDigit).take(2) }, Modifier.width(80.dp),
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Text("  h  ")
                    OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(2) }, Modifier.width(80.dp),
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Text("  min")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm((hours.toIntOrNull() ?: 0).coerceIn(0, 12) * 60 + (minutes.toIntOrNull() ?: 0).coerceIn(0, 59))
            }) { Text("Ajouter") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

@Composable
fun LinkDialog(onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val valid = url.trim().let { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("webcal://") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter un agenda") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nom (ex. Cours)") }, singleLine = true)
                OutlinedTextField(url, { url = it }, label = { Text("Lien ICS") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(name, url) }, enabled = valid) { Text("Ajouter") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}


// ===================== Réveils manuels =====================

fun ringtoneTitle(context: android.content.Context, uri: String?): String? {
    val u = uri?.let { Uri.parse(it) } ?: RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
    return try { u?.let { RingtoneManager.getRingtone(context, it)?.getTitle(context) } } catch (_: Exception) { null }
}

/** Avertissement si une autorisation indispensable à l'écran de réveil manque. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissingPermissionsBanner(openSettings: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }
    val nm = context.getSystemService(NotificationManager::class.java)
    val missing = remember(tick) {
        buildList {
            if (!nm.areNotificationsEnabled()) add("notifications")
            if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) add("plein écran")
            if (!AndroidSettings.canDrawOverlays(context)) add("affichage par-dessus les autres applis")
            if (!AlarmScheduler.canScheduleExact(context)) add("alarmes exactes")
        }
    }
    if (missing.isEmpty()) return
    Card(
        onClick = openSettings,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(10.dp))
            Text(
                "Autorisation manquante (${missing.joinToString(", ")}) : l'écran pour arrêter le réveil peut ne pas s'afficher. Touche pour corriger.",
                color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualTab(store: Store, settings: Settings, openSettings: () -> Unit) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf<ManualAlarm?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now = System.currentTimeMillis() / 1000 } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { MissingPermissionsBanner(openSettings) }
            if (settings.manualAlarms.isEmpty()) item {
                Text(
                    "Aucun réveil. Appuie sur + pour en ajouter un.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 24.dp)
                )
            }
            items(settings.manualAlarms, key = { it.id }) { a ->
                val next = remember(a, now) { ManualPlanner.nextTrigger(a) }
                val subtitle = when {
                    !a.enabled -> "Inactive"
                    a.days.isEmpty() && next != null ->
                        dayLabel(Instant.ofEpochSecond(next).atZone(java.time.ZoneId.systemDefault()).toLocalDate())
                    else -> ManualPlanner.describeDays(a.days)
                }
                Card(
                    onClick = { editing = a },
                    colors = CardDefaults.cardColors(
                        containerColor = if (a.enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    ),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                listOf(a.label, subtitle).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "%02d:%02d".format(a.hour, a.minute),
                                fontSize = 56.sp,
                                fontWeight = if (a.enabled) FontWeight.Bold else FontWeight.Light
                            )
                            if (a.enabled && next != null) {
                                Text(ManualPlanner.formatIn(next, now), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Switch(a.enabled, { v ->
                            store.upsertManual(a.copy(enabled = v))
                            AlarmScheduler.reschedule(context)
                        })
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { editing = ManualAlarm(id = store.nextManualId(), hour = 7, minute = 0) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)
        ) { Icon(Icons.Default.Add, "Ajouter un réveil") }
    }

    editing?.let { alarm ->
        val isNew = settings.manualAlarms.none { it.id == alarm.id }
        ManualAlarmDialog(
            initial = alarm,
            isNew = isNew,
            onDismiss = { editing = null },
            onSave = { saved ->
                val enabled = saved.copy(enabled = true)
                store.upsertManual(enabled)
                AlarmScheduler.reschedule(context)
                ManualPlanner.nextTrigger(enabled)?.let {
                    Toast.makeText(context, "Réveil réglé : sonne ${ManualPlanner.formatIn(it)}", Toast.LENGTH_SHORT).show()
                }
                editing = null
            },
            onDelete = {
                store.deleteManual(alarm.id)
                AlarmScheduler.reschedule(context)
                editing = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualAlarmDialog(initial: ManualAlarm, isNew: Boolean, onDismiss: () -> Unit, onSave: (ManualAlarm) -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    var alarm by remember { mutableStateOf(initial) }
    val ringtoneLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri: Uri? = res.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            alarm = alarm.copy(ringtoneUri = uri?.toString())
        }
    }
    val letters = listOf("L", "M", "M", "J", "V", "S", "D")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Nouveau réveil" else "Modifier le réveil") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Heure
                Text(
                    "%02d:%02d".format(alarm.hour, alarm.minute),
                    fontSize = 56.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().clickable {
                        TimePickerDialog(context, { _, h, m -> alarm = alarm.copy(hour = h, minute = m) }, alarm.hour, alarm.minute, true).show()
                    },
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                // Jours
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    letters.forEachIndexed { i, l ->
                        val day = i + 1
                        val on = day in alarm.days
                        Surface(
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(34.dp).clickable {
                                alarm = alarm.copy(days = if (on) alarm.days - day else alarm.days + day)
                            }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(l, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Text(ManualPlanner.describeDays(alarm.days), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Nom
                OutlinedTextField(
                    alarm.label, { alarm = alarm.copy(label = it.take(40)) },
                    label = { Text("Nom (ex. Sport)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                // Sonnerie
                val ringName = remember(alarm.ringtoneUri) {
                    if (alarm.ringtoneUri == null) "Celle des réglages" else ringtoneTitle(context, alarm.ringtoneUri) ?: "Sonnerie choisie"
                }
                Row(
                    Modifier.fillMaxWidth().clickable {
                        ringtoneLauncher.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Sonnerie du réveil")
                            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, alarm.ringtoneUri?.let { Uri.parse(it) })
                        })
                    }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.MusicNote, null)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Sonnerie")
                        Text(ringName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (alarm.ringtoneUri != null) {
                        TextButton(onClick = { alarm = alarm.copy(ringtoneUri = null) }) { Text("Par défaut") }
                    }
                }
                if (!isNew) {
                    TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp)); Text("Supprimer ce réveil")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(alarm) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}
