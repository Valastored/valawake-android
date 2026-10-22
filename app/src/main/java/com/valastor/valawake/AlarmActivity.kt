package com.valastor.valawake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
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
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Écran plein écran qui s'affiche quand le réveil sonne (même téléphone verrouillé). */
class AlarmActivity : ComponentActivity() {

    private val finishedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(
            this, finishedReceiver, IntentFilter(AlarmService.ACTION_FINISHED), ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: "Réveil"
        val location = intent.getStringExtra(AlarmScheduler.EXTRA_LOCATION) ?: ""
        val courseStart = intent.getLongExtra(AlarmScheduler.EXTRA_COURSE_START, 0L)
        val snoozeMin = Store.get(this).settings.value.snoozeMinutes

        setContent {
            var now by remember { mutableStateOf(LocalTime.now(PARIS)) }
            LaunchedEffect(Unit) { while (true) { now = LocalTime.now(PARIS); delay(1000) } }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0xFF4A148C), Color(0xFF9C27B0), Color(0xFFFF9800)))),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(32.dp)
                ) {
                    Text("⏰", fontSize = 64.sp)
                    Text(
                        now.format(DateTimeFormatter.ofPattern("HH:mm")),
                        fontSize = 84.sp, fontWeight = FontWeight.Bold, color = Color.White
                    )
                    Spacer(Modifier.height(16.dp))
                    if (courseStart > 0) {
                        val start = Instant.ofEpochSecond(courseStart).atZone(PARIS)
                        val minutesLeft = ((courseStart - System.currentTimeMillis() / 1000) / 60).coerceAtLeast(0)
                        Text("Premier cours", color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp)
                        Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Text(
                            "à ${start.format(DateTimeFormatter.ofPattern("HH:mm"))}" + (if (location.isNotBlank()) " · 📍 $location" else ""),
                            color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center
                        )
                        Text(
                            "dans ${minutesLeft / 60} h ${"%02d".format(minutesLeft % 60)}",
                            color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp
                        )
                    } else {
                        Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(48.dp))
                    Button(
                        onClick = { sendToService(AlarmService.ACTION_SNOOZE) },
                        modifier = Modifier.fillMaxWidth().height(60.dp),
                        shape = RoundedCornerShape(30.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.25f))
                    ) { Text("Rappel dans $snoozeMin min", fontSize = 18.sp, color = Color.White) }
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { sendToService(AlarmService.ACTION_STOP) },
                        modifier = Modifier.fillMaxWidth().height(60.dp),
                        shape = RoundedCornerShape(30.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White)
                    ) { Text("Arrêter", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4A148C)) }
                }
            }
        }
    }

    private fun sendToService(action: String) {
        startService(Intent(this, AlarmService::class.java).setAction(action))
        finish()
    }

    override fun onDestroy() {
        try { unregisterReceiver(finishedReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }
}
