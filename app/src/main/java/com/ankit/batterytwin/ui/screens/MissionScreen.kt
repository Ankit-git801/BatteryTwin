package com.ankit.batterytwin.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ankit.batterytwin.data.MissionManager
import com.ankit.batterytwin.data.MissionRecord
import com.ankit.batterytwin.ui.TwinViewModel
import com.ankit.batterytwin.ui.components.Legend
import com.ankit.batterytwin.ui.components.Marker
import com.ankit.batterytwin.ui.components.Pill
import com.ankit.batterytwin.ui.components.SectionTitle
import com.ankit.batterytwin.ui.components.Series
import com.ankit.batterytwin.ui.components.Stat
import com.ankit.batterytwin.ui.components.TimeChart
import com.ankit.batterytwin.ui.components.TwCard
import com.ankit.batterytwin.ui.components.clockAt
import com.ankit.batterytwin.ui.components.dateTime
import com.ankit.batterytwin.ui.components.fmtDuration
import com.ankit.batterytwin.ui.components.pct
import com.ankit.batterytwin.ui.theme.Tw
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun MissionScreen(vm: TwinViewModel, onBack: () -> Unit, onReplan: () -> Unit) {
    val m by vm.activeMission.collectAsState()
    val all by vm.missions.collectAsState()
    val samples by vm.missionSamples.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "back") }
            Text("Mission", style = MaterialTheme.typography.headlineMedium)
        }
        val mission = m
        if (mission == null) {
            TwCard { Text("No mission running. Plan a workload and press Start mission.", color = Tw.muted) }
        } else {
            val (segs, _) = MissionManager.decode(mission.planJson)
            val curve = MissionManager.curve(mission.predictedCurve)
            val elapsed = ((now - mission.startTs) / 60_000).toInt()
            val left = ((mission.endTs - now) / 60_000).toInt().coerceAtLeast(0)
            val actual = samples.map { (it.ts - mission.startTs) / 60_000f to it.level }
            val predNow = curve.getOrNull(elapsed / 5)
            val levelNow = samples.lastOrNull()?.level
            val drift = if (predNow != null && levelNow != null) levelNow - predNow else null

            TwCard(accent = Tw.cyan) {
                SectionTitle("Live vs twin")
                Row {
                    Stat("Now", levelNow?.let { "${it.roundToInt()}%" } ?: "—", Modifier.weight(1f))
                    Stat("Twin said", predNow?.let { "${it.roundToInt()}%" } ?: "—", Modifier.weight(1f), color = Tw.green)
                    Stat("Drift", drift?.let { "%+.1f".format(if (kotlin.math.abs(it) < 0.05f) 0f else it) } ?: "—", Modifier.weight(1f),
                        color = when { drift == null -> Tw.text; drift < -4 -> Tw.red; drift < -1.5 -> Tw.amber; else -> Tw.green })
                    Stat("Left", fmtDuration(left), Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                val horizon = ((mission.endTs - mission.startTs) / 60_000f).coerceAtLeast(10f)
                TimeChart(
                    series = listOf(
                        Series(curve.copyOf(minOf(curve.size, (horizon / 5).toInt() + 1)), Tw.green, dashed = true, width = 2.dp, xStep = 5f),
                        Series(resample(actual), Tw.cyan, width = 3.dp),
                    ),
                    xMax = horizon,
                    markers = listOf(Marker(elapsed.toFloat(), "now", Tw.text)),
                    xLabel = { clockAt(mission.startTs + (it * 60_000).toLong()) },
                )
                Legend(listOf("Twin forecast" to Tw.green, "Actual" to Tw.cyan))
                if (drift != null && drift < -4) {
                    Spacer(Modifier.height(8.dp))
                    Text("Draining faster than forecast. Re-plan to let the twin tighten the policy for the time that's left.",
                        style = MaterialTheme.typography.bodySmall, color = Tw.red)
                }
            }

            TwCard {
                SectionTitle("Plan")
                segs.forEach { s ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(s.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(fmtDuration(s.minutes), style = MaterialTheme.typography.labelLarge)
                    }
                }
                Spacer(Modifier.height(8.dp))
                val acts = MissionManager.actions(mission.actionsJson)
                Text(if (acts.isEmpty()) "No changes applied." else "Policy: " + acts.joinToString { it.label },
                    style = MaterialTheme.typography.bodySmall, color = Tw.muted)
                Text("Started ${clockAt(mission.startTs)} at ${mission.startLevel.roundToInt()}% · ends ${clockAt(mission.endTs)}",
                    style = MaterialTheme.typography.bodySmall, color = Tw.muted)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { if (vm.replanFromMission()) onReplan() }, Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("Re-plan now")
                }
                Button(onClick = { vm.endMission() }, Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Tw.red, contentColor = Tw.bg)) {
                    Text("End & restore")
                }
            }
        }

        val done = all.filter { it.state == 1 && it.actualEndLevel != null }
        if (done.isNotEmpty()) {
            TwCard {
                val mae = done.map { abs(it.actualEndLevel!! - it.predictedEndLevel) }.average()
                SectionTitle("Past missions · forecast error ${"%.1f".format(mae)} pts")
                done.take(10).forEachIndexed { i, r ->
                    PastMission(r)
                    if (i < done.lastIndex.coerceAtMost(9)) HorizontalDivider(color = Tw.stroke, modifier = Modifier.padding(vertical = 6.dp))
                }
            }
        }
        all.filter { it.state == 2 }.takeIf { it.isNotEmpty() }?.let {
            Text("${it.size} mission(s) cancelled early are excluded from accuracy.", style = MaterialTheme.typography.bodySmall, color = Tw.muted)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PastMission(r: MissionRecord) {
    val (segs, _) = MissionManager.decode(r.planJson)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(segs.joinToString(" → ") { it.activity.label }, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Text(dateTime(r.startTs) + " · twin ${pct(r.predictedSuccess.toDouble())} vs conventional ${pct(r.conventionalSuccess.toDouble())}",
                style = MaterialTheme.typography.bodySmall, color = Tw.muted)
        }
        Spacer(Modifier.width(8.dp))
        val err = r.actualEndLevel!! - r.predictedEndLevel
        Pill("${r.predictedEndLevel.roundToInt()}→${r.actualEndLevel.roundToInt()}%", if (abs(err) <= 3) Tw.green else Tw.amber)
    }
}

/** Turns irregular (minute, level) points into a per-minute series for the chart. */
private fun resample(points: List<Pair<Float, Float>>): FloatArray {
    if (points.isEmpty()) return FloatArray(0)
    val n = points.last().first.toInt().coerceAtLeast(1) + 1
    val out = FloatArray(n)
    var j = 0
    for (i in 0 until n) {
        while (j + 1 < points.size && points[j + 1].first <= i) j++
        out[i] = points[j].second
    }
    return out
}
