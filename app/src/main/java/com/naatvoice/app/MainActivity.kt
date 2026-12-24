package com.naatvoice.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val Bg = Color(0xFF090D18)
private val Aqua = Color(0xFF20E6D2)

class MainActivity : ComponentActivity() {
    private val engine = LiveDelayEngine()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var live by remember { mutableStateOf(false) }
            var delay by remember { mutableFloatStateOf(380f) }
            var feedback by remember { mutableFloatStateOf(32f) }
            var level by remember { mutableFloatStateOf(35f) }
            var mode by remember { mutableStateOf("800ms") }
            var status by remember { mutableStateOf("MIC OFF • READY") }
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                if (ok) {
                    live = engine.start(delay.toInt(), feedback / 100f, level / 100f)
                    status = if (live) "LIVE • AUDIO ENGINE RUNNING" else "AUDIO START FAILED"
                } else status = "MIC PERMISSION REQUIRED"
            }
            MaterialTheme(colorScheme = darkColorScheme(primary = Aqua, background = Bg, surface = Color(0xFF151D2D))) {
                Surface(Modifier.fillMaxSize(), color = Bg) {
                    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("NAAT VOICE", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                                Text("LIVE DELAY PEDAL", color = Aqua, fontSize = 10.sp, letterSpacing = 3.sp)
                            }
                            Box(Modifier.size(11.dp).background(if (live) Aqua else Color.Gray, CircleShape))
                            Spacer(Modifier.width(7.dp))
                            Text(if (live) "ON AIR" else "STANDBY", color = if (live) Aqua else Color.LightGray, fontSize = 10.sp)
                        }
                        Spacer(Modifier.height(14.dp))
                        Column(
                            Modifier.fillMaxWidth().weight(1f)
                                .background(Brush.linearGradient(listOf(Color(0xFF1B2940), Color(0xFF111A29))), RoundedCornerShape(26.dp))
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("MAIN DELAY PEDAL", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                            Spacer(Modifier.height(12.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Dial("E.LEVEL", level, "%", Modifier.weight(1f)) { level = it; engine.update(delay.toInt(), feedback / 100f, level / 100f) }
                                Dial("FEEDBACK", feedback, "%", Modifier.weight(1f)) { feedback = it; engine.update(delay.toInt(), feedback / 100f, level / 100f) }
                                Dial("TIME", delay, "ms", Modifier.weight(1f), 50f, 3200f) { delay = it; engine.update(delay.toInt(), feedback / 100f, level / 100f) }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text("DELAY MODE", color = Color(0xFF9EADC4), fontSize = 10.sp, letterSpacing = 2.sp)
                            Spacer(Modifier.height(7.dp))
                            listOf("50ms", "200ms", "800ms", "3200ms", "MOD", "ANALOG", "HOLD").chunked(4).forEach { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    row.forEach { item ->
                                        Button(
                                            onClick = {
                                                mode = item
                                                delay = when (item) { "50ms" -> 50f; "200ms" -> 200f; "800ms" -> 800f; "3200ms" -> 3200f; else -> delay }
                                                engine.update(delay.toInt(), feedback / 100f, level / 100f)
                                            },
                                            modifier = Modifier.weight(1f).height(36.dp),
                                            contentPadding = PaddingValues(1.dp),
                                            shape = RoundedCornerShape(9.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = if (mode == item) Aqua else Color(0xFF26364D), contentColor = if (mode == item) Bg else Color.White)
                                        ) { Text(item, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(status, color = if (live) Aqua else Color(0xFF9EADC4), fontSize = 9.sp, letterSpacing = 1.sp)
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    if (live) { engine.stop(); live = false; status = "MIC OFF • READY" }
                                    else if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                        live = engine.start(delay.toInt(), feedback / 100f, level / 100f)
                                        status = if (live) "LIVE • AUDIO ENGINE RUNNING" else "AUDIO START FAILED"
                                    } else permission.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = if (live) Color(0xFFB83C55) else Aqua, contentColor = if (live) Color.White else Bg)
                            ) { Text(if (live) "STOP LIVE MIC" else "START LIVE MIC", fontWeight = FontWeight.Black, letterSpacing = 1.sp) }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Headphones recommended. Speaker monitoring may cause acoustic feedback.", color = Color(0xFF7F8DA4), fontSize = 9.sp)
                    }
                }
            }
        }
    }
    override fun onDestroy() { engine.stop(); super.onDestroy() }
}

@Composable
private fun Dial(label: String, value: Float, unit: String, modifier: Modifier = Modifier,
                 min: Float = 0f, max: Float = 100f, change: (Float) -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(70.dp).background(Brush.linearGradient(listOf(Color(0xFF3B526E), Color(0xFF0A111D))), CircleShape)
            .padding(5.dp).background(Color(0xFF101A29), CircleShape), contentAlignment = Alignment.Center) {
            Text(value.toInt().toString(), color = Aqua, fontSize = 18.sp, fontWeight = FontWeight.Black)
        }
        Text(unit, color = Color(0xFF9EADC4), fontSize = 9.sp)
        Text(label, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Slider(value = value.coerceIn(min, max), onValueChange = change, valueRange = min..max,
            colors = SliderDefaults.colors(thumbColor = Aqua, activeTrackColor = Aqua, inactiveTrackColor = Color(0xFF34445A)))
    }
}
