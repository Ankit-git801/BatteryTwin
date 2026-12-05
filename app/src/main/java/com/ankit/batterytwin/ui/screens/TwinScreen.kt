package com.ankit.batterytwin.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ankit.batterytwin.engine.Activity
import com.ankit.batterytwin.ui.TwinViewModel
import com.ankit.batterytwin.ui.components.Band
import com.ankit.batterytwin.ui.components.Legend
import com.ankit.batterytwin.ui.components.Marker
import com.ankit.batterytwin.ui.components.Pill
import com.ankit.batterytwin.ui.components.SectionTitle
import com.ankit.batterytwin.ui.components.Series
import com.ankit.batterytwin.ui.components.Stat
import com.ankit.batterytwin.ui.components.TimeChart
import com.ankit.batterytwin.ui.components.TwCard
import com.ankit.batterytwin.ui.components.clockIn
import com.ankit.batterytwin.ui.components.fmtDuration
import com.ankit.batterytwin.ui.components.pct
import com.ankit.batterytwin.ui.theme.Tw
import kotlin.math.roundToInt

@Composable
fun TwinScreen(vm: TwinViewModel, onPlan: () -> Unit, onMission: () -> Unit, onPermissions: () -> Unit, needsPermissions: Boolean) {
    val s by vm.latest.collectAsState()
    val model by vm.model.collectAsState()
    val fc by vm.forecast.collectAsState()
    val count by vm.sampleCount.collectAsState()
    val mission by vm.activeMission.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("BatteryTwin", style = MaterialTheme.typography.headlineMedium)
                Text("Digital twin of your battery", style = MaterialTheme.typography.bodySmall, color = Tw.muted)
            }
            val learned = model?.calibration?.observedActivities ?: 0
            Pill(if (count < 30) "Learning · $count samples" else (if (learned > 0) "In sync · $learned activities learned" else "In sync · $count samples"), if (count < 30) Tw.amber else Tw.green, icon = Icons.Rounded.Sync)
        }

        if (needsPermissions) {
            TwCard(accent = Tw.amber, onClick = onPermissions) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WarningAmber, null, tint = Tw.amber)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Give the twin more senses", style = MaterialTheme.typography.titleMedium)
                        Text("Usage access lets it learn per-app drain; notifications keep it in sync.", style = MaterialTheme.typography.bodySmall, color = Tw.muted)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = Tw.muted)
                }
            }
        }

        if (mission != null) {
            TwCard(accent = Tw.cyan, onClick = onMission) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Bolt, null, tint = Tw.cyan)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Mission in progress", style = MaterialTheme.typography.titleMedium)
                        val left = ((mission!!.endTs - System.currentTimeMillis()) / 60_000).toInt().coerceAtLeast(0)
                        Text("${fmtDuration(left)} left · twin predicted ${pct(mission!!.predictedSuccess.toDouble())} success", style = MaterialTheme.typography.bodySmall, color = Tw.muted)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = Tw.muted)
                }
            }
        }

        // Live battery
        TwCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val level = s?.level ?: model?.battery?.levelPct?.toFloat() ?: 0f
                LevelRing(level, s?.charging == true)
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row {
                        val watts = s?.powerMw?.let { it * (model?.calibration?.sensorScale ?: 1.0) / 1000.0 }
                        Stat("Draw now", if (s?.charging == true) "Charging" else watts?.let { "%.2f W".format(it) } ?: "—", Modifier.weight(1f), color = Tw.cyan)
                        Stat("Temp", s?.let { "%.1f °C".format(it.tempC) } ?: "—", Modifier.weight(1f))
                    }
                    Row {
                        Stat("Capacity", model?.let { "${it.capacityMah.roundToInt()} mAh" } ?: "—", Modifier.weight(1f))
                        Stat("Voltage", s?.let { "%.2f V".format(it.voltageMv / 1000f) } ?: "—", Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            val act = s?.let { runCatching { Activity.valueOf(it.activity).label }.getOrNull() } ?: "—"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Context detected", style = MaterialTheme.typography.bodySmall, color = Tw.muted, modifier = Modifier.weight(1f))
                Pill(act, Tw.violet)
            }
        }

        // Forecast
        TwCard {
            SectionTitle("If you carry on like this")
            val f = fc
            val m = model
            if (s?.charging == true) {
                val rem = vm.chargeTimeRemainingMin()
                Text(if (rem != null) "Full in about ${fmtDuration(rem)} (at ${clockIn(rem)})" else "Charging — forecast resumes when you unplug.",
                    style = MaterialTheme.typography.titleMedium)
            } else if (f != null && f.p50.isNotEmpty()) {
                val dep = f.medianDepletionMin
                val lo = f.p10.indexOfFirst { it <= 0.5f }.takeIf { it >= 0 }
                val hi = f.p90.indexOfFirst { it <= 0.5f }.takeIf { it >= 0 }
                if (dep != null) {
                    Text("Empty around ${clockIn(dep)}", style = MaterialTheme.typography.titleLarge)
                    Text("in ${fmtDuration(dep)} · 80% range ${lo?.let { fmtDuration(it) } ?: "?"} – ${hi?.let { fmtDuration(it) } ?: "> 24h"}",
                        style = MaterialTheme.typography.bodySmall, color = Tw.muted)
                } else {
                    Text("Still running this time tomorrow", style = MaterialTheme.typography.titleLarge)
                    Text("Expected level then: ${f.p50.last().roundToInt()}% (range ${f.p10.last().roundToInt()}–${f.p90.last().roundToInt()}%)", style = MaterialTheme.typography.bodySmall, color = Tw.muted)
                }
                Spacer(Modifier.height(10.dp))
                val markers = mutableListOf<Marker>()
                m?.charge?.medianMinutes?.let { if (it < 24 * 60) markers += Marker(it.toFloat(), "usual charge", Tw.amber) }
                TimeChart(
                    series = listOf(Series(f.p50, Tw.green)),
                    band = Band(f.p10, f.p90, Tw.green.copy(alpha = 0.16f)),
                    xMax = f.horizonMin.toFloat(),
                    markers = markers,
                )
                Legend(listOf("Median forecast" to Tw.green, "80% band" to Tw.green.copy(alpha = 0.4f)))
            } else {
                Text("Building the forecast…", color = Tw.muted)
            }
            m?.charge?.let { c ->
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Power, null, tint = Tw.amber, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    val text = if (c.medianMinutes == null) "Learning your charging routine (${c.sessionsUsed}/3 plug-ins seen)"
                    else {
                        val p4 = c.withinHours.firstOrNull { it.first == 4 }?.second
                        "Next charge likely around ${clockIn(c.medianMinutes)}" + (p4?.let { " · ${pct(it)} chance within 4 h" } ?: "")
                    }
                    Text(text, style = MaterialTheme.typography.bodySmall, color = Tw.muted)
                }
            }
        }

        // Ask the twin
        TwCard(accent = Tw.green, onClick = onPlan) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Insights, null, tint = Tw.green)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Will my battery make it?", style = MaterialTheme.typography.titleMedium)
                    Text("Tell the twin what you plan to do. It simulates 400 futures and picks the cheapest way to get you there.",
                        style = MaterialTheme.typography.bodySmall, color = Tw.muted)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = Tw.muted)
            }
        }

        // Model state
        model?.let { m ->
            TwCard {
                SectionTitle("Twin model")
                Row {
                    Stat("Data", if (m.hoursOfData < 48) "%.1f h".format(m.hoursOfData) else "${(m.hoursOfData / 24).roundToInt()} days", Modifier.weight(1f), sub = "${m.samples} samples")
                    Stat("Device factor", "×%.2f".format(m.calibration.globalFactor), Modifier.weight(1f), sub = "vs reference phone")
                    Stat("Sensor scale", "×%.2f".format(m.calibration.sensorScale), Modifier.weight(1f), sub = "self-calibrated")
                }
                Spacer(Modifier.height(8.dp))
                Text("Capacity: ${m.capacitySource.lowercase()}.", style = MaterialTheme.typography.bodySmall, color = Tw.muted)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun LevelRing(level: Float, charging: Boolean) {
    val color = when {
        charging -> Tw.cyan
        level > 50 -> Tw.green
        level > 20 -> Tw.amber
        else -> Tw.red
    }
    Box(Modifier.size(118.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = 11.dp.toPx()
            val inset = sw / 2
            val arc = Size(size.width - sw, size.height - sw)
            drawArc(Tw.surface2, 135f, 270f, false, Offset(inset, inset), arc, style = Stroke(sw, cap = StrokeCap.Round))
            drawArc(
                Brush.sweepGradient(listOf(color.copy(alpha = 0.6f), color)), 135f, 270f * (level / 100f).coerceIn(0f, 1f), false,
                Offset(inset, inset), arc, style = Stroke(sw, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${level.roundToInt()}%", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(if (charging) "charging" else "battery", style = MaterialTheme.typography.labelSmall, color = Tw.muted)
        }
    }
}
