package com.ankit.batterytwin.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ankit.batterytwin.ui.TwinViewModel
import com.ankit.batterytwin.ui.components.BarRow
import com.ankit.batterytwin.ui.components.HourBars
import com.ankit.batterytwin.ui.components.SectionTitle
import com.ankit.batterytwin.ui.components.Series
import com.ankit.batterytwin.ui.components.Stat
import com.ankit.batterytwin.ui.components.TimeChart
import com.ankit.batterytwin.ui.components.TwCard
import com.ankit.batterytwin.ui.components.clockAt
import com.ankit.batterytwin.ui.components.fmtDuration
import com.ankit.batterytwin.ui.theme.Tw
import java.util.Calendar
import kotlin.math.roundToInt

@Composable
fun InsightsScreen(vm: TwinViewModel) {
    LaunchedEffect(Unit) { vm.loadInsights() }
    val ins by vm.insights.collectAsState()
    val model by vm.model.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Insights", style = MaterialTheme.typography.headlineMedium)
        Text("What the twin has learned, and how well it predicts.", style = MaterialTheme.typography.bodyMedium, color = Tw.muted)

        val i = ins
        if (i == null) { Text("Crunching your history…", color = Tw.muted); return@Column }

        TwCard(accent = Tw.green) {
            SectionTitle("Forecast accuracy (backtest, +60 min)")
            val b = i.backtest
            if (b == null) {
                Text("Needs a few hours of unplugged history. Keep monitoring on and come back later.", color = Tw.muted)
            } else {
                Row {
                    Stat("Conventional", "±%.2f pts".format(b.linearMae), Modifier.weight(1f), color = Tw.red, sub = "rate extrapolation")
                    Stat("BatteryTwin", "±%.2f pts".format(b.twinMae), Modifier.weight(1f), color = Tw.green, sub = "context-aware")
                    val better = if (b.linearMae > 0) (1 - b.twinMae / b.linearMae) * 100 else 0.0
                    Stat("Improvement", "${better.roundToInt()}%", Modifier.weight(1f), color = if (better >= 0) Tw.green else Tw.red, sub = "${b.cases} cases")
                }
                Spacer(Modifier.height(8.dp))
                Text("At many past moments, both methods predicted the level an hour ahead using only data before that moment; the numbers are the average miss in percentage points.",
                    style = MaterialTheme.typography.bodySmall, color = Tw.muted)
            }
        }

        if (i.levelHistory.size > 2) {
            TwCard {
                SectionTitle("Last ${fmtDuration(i.historyMinutes)}")
                val start = System.currentTimeMillis() - i.historyMinutes * 60_000L
                TimeChart(listOf(Series(i.levelHistory, Tw.cyan, xStep = 5f)), xMax = i.historyMinutes.toFloat(),
                    xLabel = { clockAt(start + (it * 60_000).toLong()) })
            }
        }

        TwCard {
            SectionTitle("Measured power by activity")
            if (i.byActivity.isEmpty()) Text("Use your phone normally; activities appear as the twin observes them.", color = Tw.muted)
            val max = i.byActivity.maxOfOrNull { maxOf(it.second, it.first.referenceMw) } ?: 1.0
            i.byActivity.forEach { (a, mw, n) ->
                BarRow(a.label, "%.2f W".format(mw / 1000), (mw / max).toFloat(), Tw.cyan,
                    sub = "$n samples · reference phone %.2f W".format(a.referenceMw / 1000))
            }
        }

        TwCard {
            SectionTitle("Battery used by app (14 days)")
            if (i.topApps.isEmpty()) Text(if (vm.reader.hasUsageAccess()) "No unplugged app usage recorded yet. Use your phone off the charger for a while." else "Grant Usage access in Settings so the twin can attribute drain to apps.", color = Tw.muted)
            val max = i.topApps.maxOfOrNull { it.second } ?: 1.0
            i.topApps.forEach { (name, pctUsed, min) ->
                BarRow(name, "%.1f%%".format(pctUsed), (pctUsed / max).toFloat(), Tw.violet, sub = "${fmtDuration(min)} on screen")
            }
        }

        model?.charge?.let { c ->
            TwCard {
                SectionTitle("When you plug in")
                if (c.sessionsUsed == 0) Text("No charging sessions recorded yet.", color = Tw.muted)
                else {
                    HourBars(c.hourlyRate, Tw.amber.copy(alpha = 0.55f), highlight = Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
                    Text("${c.sessionsUsed} plug-ins learned${if (c.weekly) " (weekly pattern)" else ""}. Highlighted bar = this hour.",
                        style = MaterialTheme.typography.bodySmall, color = Tw.muted)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
