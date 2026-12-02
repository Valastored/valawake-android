package com.valastor.valawake

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Écran plein écran qui s'affiche quand le réveil sonne (même téléphone verrouillé). */
class AlarmActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            val info by AlarmService.ringing.collectAsState()
            // Plus rien ne sonne (arrêté depuis la notification, fin des 10 min…) : on ferme
            LaunchedEffect(info) { if (info == null) finish() }
            info?.let { RingingScreen(it, snoozeMinutes = Store.get(this).settings.value.snoozeMinutes) { action ->
                AlarmService.send(this, action)
                finish()
            } }
        }
    }
}

/** Écran « ça sonne » : utilisé par AlarmActivity et par l'app quand on l'ouvre pendant que ça sonne. */
@Composable
fun RingingScreen(info: RingInfo, snoozeMinutes: Int, onAction: (String) -> Unit) {
    var now by remember { mutableStateOf(LocalTime.now(PARIS)) }
    LaunchedEffect(Unit) { while (true) { now = LocalTime.now(PARIS); delay(1000) } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF4A148C), Color(0xFF9C27B0), Color(0xFFFF9800)))),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Text(if (info.timerId >= 0) "⏳" else "⏰", fontSize = 64.sp)
            Text(now.format(DateTimeFormatter.ofPattern("HH:mm")), fontSize = 84.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(16.dp))
            if (info.courseStart > 0) {
                val start = Instant.ofEpochSecond(info.courseStart).atZone(PARIS)
                val minutesLeft = ((info.courseStart - System.currentTimeMillis() / 1000) / 60).coerceAtLeast(0)
                Text("Premier cours", color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp)
                Text(info.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(
                    "à ${start.format(DateTimeFormatter.ofPattern("HH:mm"))}" + (if (info.location.isNotBlank()) " · 📍 ${info.location}" else ""),
                    color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center
                )
                Text("dans ${minutesLeft / 60} h ${"%02d".format(minutesLeft % 60)}", color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp)
            } else {
                if (info.timerId >= 0) Text("Temps écoulé", color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp)
                Text(info.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(48.dp))
            Button(
                onClick = { onAction(AlarmService.ACTION_SNOOZE) },
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(30.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.25f))
            ) { Text(if (info.timerId >= 0) "+1 min" else "Rappel dans $snoozeMinutes min", fontSize = 18.sp, color = Color.White) }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { onAction(AlarmService.ACTION_STOP) },
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(30.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White)
            ) { Text("Arrêter", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4A148C)) }
        }
    }
}
