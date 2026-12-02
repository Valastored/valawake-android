package com.valastor.valawake

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Heure actuelle (ms) rafraîchie régulièrement tant qu'il y a quelque chose qui tourne. */
@Composable
private fun tickingNow(active: Boolean, periodMs: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active, periodMs) {
        now = System.currentTimeMillis()
        while (active) { delay(periodMs); now = System.currentTimeMillis() }
    }
    return now
}

// ===================== Minuteurs =====================

@Composable
fun TimersTab(store: Store, settings: Settings) {
    val context = LocalContext.current
    var showNew by remember { mutableStateOf(false) }
    val now = tickingNow(settings.timers.any { it.running }, 200)

    Box(Modifier.fillMaxSize()) {
        if (settings.timers.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.HourglassEmpty, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text("Aucun minuteur. Appuie sur + pour en créer un.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 100.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(settings.timers, key = { it.id }) { t -> TimerCard(t, now) }
        }
        FloatingActionButton(
            onClick = { showNew = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)
        ) { Icon(Icons.Default.Add, "Nouveau minuteur") }
    }

    if (showNew) NewTimerDialog(
        onDismiss = { showNew = false },
        onCreate = { ms, label ->
            showNew = false
            ClockManager.createTimer(context, ms, label)
        }
    )
}

@Composable
private fun TimerCard(t: TimerItem, now: Long) {
    val context = LocalContext.current
    val remaining = t.remaining(now)
    val progress = if (t.durationMs > 0) (remaining.toFloat() / maxOf(t.durationMs, remaining)).coerceIn(0f, 1f) else 0f
    val ringColor = if (t.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val trackColor = MaterialTheme.colorScheme.surface

    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.displayName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = { ClockManager.delete(context, t.id) }) { Icon(Icons.Default.Close, "Supprimer") }
            }
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).padding(end = 8.dp)
                    .clickable { if (t.running) ClockManager.pause(context, t.id) else ClockManager.start(context, t.id) },
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.fillMaxSize().padding(6.dp)) {
                    val stroke = 7.dp.toPx()
                    val d = size.minDimension - stroke
                    val topLeft = Offset((size.width - d) / 2, (size.height - d) / 2)
                    drawArc(trackColor, 0f, 360f, false, topLeft, Size(d, d), style = Stroke(stroke))
                    drawArc(ringColor, -90f, 360f * progress, false, topLeft, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(formatCountdown(remaining), fontSize = if (remaining >= 3_600_000) 22.sp else 30.sp, fontWeight = FontWeight.Light)
                    Icon(if (t.running) Icons.Default.Pause else Icons.Default.PlayArrow, if (t.running) "Pause" else "Lancer", Modifier.size(34.dp))
                }
            }
            if (t.isActive) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { ClockManager.reset(context, t.id) }) { Text("Réinit.") }
                    TextButton(onClick = { ClockManager.addMinute(context, t.id) }) { Text("+1 min") }
                }
            }
        }
    }
}

@Composable
private fun NewTimerDialog(onDismiss: () -> Unit, onCreate: (Long, String) -> Unit) {
    var h by remember { mutableStateOf("0") }
    var m by remember { mutableStateOf("5") }
    var s by remember { mutableStateOf("0") }
    var label by remember { mutableStateOf("") }
    val total = ((h.toLongOrNull() ?: 0) * 3600 + (m.toLongOrNull() ?: 0) * 60 + (s.toLongOrNull() ?: 0)) * 1000
    val presets = listOf(1, 3, 5, 10, 15, 30)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nouveau minuteur") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NumberField(h, { h = it }, "h")
                    NumberField(m, { m = it }, "min")
                    NumberField(s, { s = it }, "s")
                }
                // Durées rapides
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.take(3).forEach { p -> AssistChip({ h = "0"; m = "$p"; s = "0" }, { Text("$p min") }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.drop(3).forEach { p -> AssistChip({ h = "0"; m = "$p"; s = "0" }, { Text("$p min") }) }
                }
                OutlinedTextField(label, { label = it.take(30) }, label = { Text("Nom (facultatif)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(total, label) }, enabled = total > 0) { Text("Démarrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

@Composable
private fun NumberField(value: String, onChange: (String) -> Unit, unit: String) {
    OutlinedTextField(
        value, { v -> onChange(v.filter(Char::isDigit).take(2)) }, Modifier.width(66.dp),
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
    )
    Text(" $unit  ")
}

// ===================== Chronomètre =====================

@Composable
fun StopwatchTab(settings: Settings) {
    val context = LocalContext.current
    val w = settings.stopwatch
    val now = tickingNow(w.running, 33)
    val elapsed = w.elapsed(now)

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(36.dp))
        Text(
            formatStopwatch(elapsed),
            fontSize = if (elapsed >= 3_600_000) 52.sp else 68.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
            color = if (w.running) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (w.laps.isNotEmpty()) {
            Text(
                "Tour ${w.laps.size + 1} · ${formatStopwatch(elapsed - w.laps.last())}",
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(28.dp))

        if (!w.running && elapsed == 0L) {
            Button(onClick = { ClockManager.swStart(context) }, Modifier.fillMaxWidth().height(96.dp), shape = RoundedCornerShape(48.dp)) {
                Text("Démarrer", fontSize = 26.sp)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(
                    onClick = { if (w.running) ClockManager.swLap(context) else ClockManager.swReset(context) },
                    Modifier.weight(1f).height(72.dp), shape = RoundedCornerShape(36.dp)
                ) { Text(if (w.running) "Tour" else "Réinitialiser", fontSize = 18.sp) }
                Button(
                    onClick = { if (w.running) ClockManager.swPause(context) else ClockManager.swStart(context) },
                    Modifier.weight(1f).height(72.dp), shape = RoundedCornerShape(36.dp)
                ) { Text(if (w.running) "Pause" else "Reprendre", fontSize = 18.sp) }
            }
        }

        if (w.laps.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            // Meilleur et pire tour en couleur
            val lapTimes = w.laps.mapIndexed { i, total -> total - (if (i == 0) 0L else w.laps[i - 1]) }
            val best = if (lapTimes.size > 1) lapTimes.indexOf(lapTimes.min()) else -1
            val worst = if (lapTimes.size > 1) lapTimes.indexOf(lapTimes.max()) else -1
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                itemsIndexed(w.laps.indices.reversed().toList()) { _, i ->
                    val color = when (i) {
                        best -> androidx.compose.ui.graphics.Color(0xFF43A047)
                        worst -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text("Tour ${i + 1}", Modifier.weight(1f), color = color)
                        Text(formatStopwatch(lapTimes[i]), Modifier.weight(1f), color = color, fontFamily = FontFamily.Monospace)
                        Text(formatStopwatch(w.laps[i]), color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
