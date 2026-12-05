package com.ankit.batterytwin.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ankit.batterytwin.engine.ActionMode
import com.ankit.batterytwin.engine.Activity
import com.ankit.batterytwin.engine.NetworkKind
import com.ankit.batterytwin.engine.PolicyAction
import com.ankit.batterytwin.engine.Segment
import com.ankit.batterytwin.engine.SimResult
import com.ankit.batterytwin.ui.PlanOutcome
import com.ankit.batterytwin.ui.Templates
import com.ankit.batterytwin.ui.TwinViewModel
import com.ankit.batterytwin.ui.components.Band
import com.ankit.batterytwin.ui.components.Legend
import com.ankit.batterytwin.ui.components.Marker
import com.ankit.batterytwin.ui.components.Pill
import com.ankit.batterytwin.ui.components.SectionTitle
import com.ankit.batterytwin.ui.components.Series
import com.ankit.batterytwin.ui.components.TimeChart
import com.ankit.batterytwin.ui.components.TwCard
import com.ankit.batterytwin.ui.components.clockIn
import com.ankit.batterytwin.ui.components.fmtDuration
import com.ankit.batterytwin.ui.components.pct
import com.ankit.batterytwin.ui.components.probColor
import com.ankit.batterytwin.ui.theme.Tw
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanScreen(vm: TwinViewModel, onMissionStarted: () -> Unit) {
    val d by vm.draft.collectAsState()
    val outcome by vm.outcome.collectAsState()
    val busy by vm.busy.collectAsState()
    val model by vm.model.collectAsState()
    val mission by vm.activeMission.collectAsState()
    val scroll = rememberScrollState()

    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Plan a workload", style = MaterialTheme.typography.headlineMedium)
        Text("What do you need your phone for before the next charger?", style = MaterialTheme.typography.bodyMedium, color = Tw.muted)

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Templates.all.forEach { t ->
                AssistChip(onClick = { vm.applyTemplate(t) }, label = { Text(t.name) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = Tw.surface, labelColor = Tw.text))
            }
        }

        TwCard {
            SectionTitle("Tasks · ${fmtDuration(d.segments.sumOf { it.minutes })}")
            d.segments.forEachIndexed { i, seg ->
                SegmentRow(
                    seg,
                    onChange = { n -> vm.updateDraft { dr -> dr.copy(segments = dr.segments.toMutableList().also { it[i] = n }) } },
                    onRemove = { vm.updateDraft { dr -> dr.copy(segments = dr.segments.toMutableList().also { it.removeAt(i) }) } },
                )
                if (i < d.segments.lastIndex) HorizontalDivider(color = Tw.stroke, modifier = Modifier.padding(vertical = 6.dp))
            }
            TextButton(onClick = { vm.updateDraft { it.copy(segments = it.segments + Segment(Activity.BROWSING, 30)) } }) {
                Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Add task")
            }
        }

        TwCard {
            SectionTitle("Conditions")
            Text("Network", style = MaterialTheme.typography.bodySmall, color = Tw.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NetworkKind.entries.forEach { n ->
                    FilterChip(selected = d.network == n, onClick = { vm.updateDraft { it.copy(network = n) } }, label = { Text(n.label) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Tw.green.copy(alpha = 0.2f), selectedLabelColor = Tw.green))
                }
            }
            LabeledSlider("Screen brightness", "${(d.brightness * 100).roundToInt()}%", d.brightness, 0f..1f) { v -> vm.updateDraft { it.copy(brightness = v) } }
            LabeledSlider("Outside temperature", "${d.tempC.roundToInt()} °C", d.tempC, -5f..45f) { v -> vm.updateDraft { it.copy(tempC = v) } }
            LabeledSlider("Tasks start in", if (d.startDelayMin == 0) "now" else "${fmtDuration(d.startDelayMin)} (${clockIn(d.startDelayMin)})",
                d.startDelayMin.toFloat(), 0f..480f) { v -> vm.updateDraft { it.copy(startDelayMin = ((v / 15).roundToInt() * 15)) } }
        }

        TwCard {
            SectionTitle("Next charging opportunity")
            val learned = model?.charge?.medianMinutes
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Use my learned routine", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (learned != null) "Usually around ${clockIn(learned)} (in ${fmtDuration(learned)})" else "Not enough plug-ins seen yet; set it manually",
                        style = MaterialTheme.typography.bodySmall, color = Tw.muted,
                    )
                }
                Switch(checked = d.autoCharger && learned != null, enabled = learned != null, onCheckedChange = { on -> vm.updateDraft { it.copy(autoCharger = on) } })
            }
            if (!d.autoCharger || learned == null) {
                LabeledSlider("Charger available in", "${fmtDuration((d.chargerHours * 60).toInt())} (${clockIn((d.chargerHours * 60).toInt())})",
                    d.chargerHours, 0.5f..24f) { v -> vm.updateDraft { it.copy(chargerHours = (v * 2).roundToInt() / 2f, autoCharger = false) } }
            }
            LabeledSlider("Confidence I want", "${(d.targetProb * 100).roundToInt()}%", d.targetProb, 0.7f..0.99f) { v -> vm.updateDraft { it.copy(targetProb = v) } }
            LabeledSlider("Never go below", "${d.reservePct}%", d.reservePct.toFloat(), 0f..20f) { v -> vm.updateDraft { it.copy(reservePct = v.roundToInt()) } }
        }

        Button(
            onClick = { vm.runPlan() }, enabled = !busy && d.segments.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp),
        ) {
            if (busy) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Tw.bg); Spacer(Modifier.width(10.dp)); Text("Simulating futures…") }
            else Text("Simulate with the twin", fontWeight = FontWeight.SemiBold)
        }

        var resultY by remember { mutableStateOf(0) }
        LaunchedEffect(outcome?.plan) { if (outcome != null) scroll.animateScrollTo(resultY) }
        outcome?.let { o ->
            Box(Modifier.onGloballyPositioned { resultY = (it.positionInParent().y - 40).toInt().coerceAtLeast(0) })
            ResultSection(vm, o, missionActive = mission != null, onStart = { vm.startMission(onMissionStarted) })
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SegmentRow(seg: Segment, onChange: (Segment) -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var withMenu by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                TextButton(onClick = { menu = true }) { Text(seg.activity.label, style = MaterialTheme.typography.titleMedium, color = Tw.text) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Activity.plannable.forEach { a ->
                        DropdownMenuItem(text = { Text(a.label) }, onClick = { onChange(seg.copy(activity = a, with = seg.with - a)); menu = false })
                    }
                }
            }
            IconButton(onClick = { onChange(seg.copy(minutes = (seg.minutes - 15).coerceAtLeast(15))) }) { Icon(Icons.Rounded.Remove, "less") }
            Text(fmtDuration(seg.minutes), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(54.dp))
            IconButton(onClick = { onChange(seg.copy(minutes = (seg.minutes + 15).coerceAtMost(720))) }) { Icon(Icons.Rounded.Add, "more") }
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "remove", tint = Tw.muted) }
        }
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            seg.with.forEach { w ->
                Pill("+ ${w.label}", Tw.cyan, Modifier.padding(end = 6.dp))
            }
            Box {
                Text(if (seg.with.isEmpty()) "+ at the same time" else "edit", style = MaterialTheme.typography.labelMedium, color = Tw.cyan,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { withMenu = true }.padding(4.dp))
                DropdownMenu(expanded = withMenu, onDismissRequest = { withMenu = false }) {
                    Activity.plannable.filter { it != seg.activity }.forEach { a ->
                        val on = a in seg.with
                        DropdownMenuItem(
                            text = { Text((if (on) "✓  " else "    ") + a.label) },
                            onClick = { onChange(seg.copy(with = if (on) seg.with - a else seg.with + a)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, onChange: (Float) -> Unit) {
    Column(Modifier.padding(top = 8.dp)) {
        Row {
            Text(label, style = MaterialTheme.typography.bodySmall, color = Tw.muted, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.labelLarge)
        }
        Slider(value = v, onValueChange = onChange, valueRange = range, steps = steps,
            colors = SliderDefaults.colors(thumbColor = Tw.green, activeTrackColor = Tw.green, inactiveTrackColor = Tw.surface2))
    }
}

@Composable
private fun ResultSection(vm: TwinViewModel, o: PlanOutcome, missionActive: Boolean, onStart: () -> Unit) {
    val ctx = LocalContext.current
    val twin = o.twinCustom
    val conv = o.plan.conventional
    val ok = twin.successProb >= o.plan.targetProb

    TwCard(accent = probColor(twin.successProb)) {
        SectionTitle("Verdict")
        Text(
            when {
                o.plan.baseline.successProb >= o.plan.targetProb -> "Yes, you'll make it"
                ok -> "You'll make it with the twin's plan"
                twin.successProb >= 0.5 -> "Risky even with savings"
                else -> "This workload won't fit"
            },
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(Modifier.height(4.dp))
        val chargerTxt = o.input.minutesToCharger?.let { "before the charger at ${clockIn(it)}" } ?: "by ${clockIn(o.input.taskEndMin)}"
        Text("${pct(twin.successProb)} chance of finishing every task above ${o.input.reservePct.roundToInt()}% $chargerTxt.",
            style = MaterialTheme.typography.bodyMedium, color = Tw.muted)
        Spacer(Modifier.height(14.dp))
        CompareTable(conv, o.plan.baseline, twin, o.input.segments.sumOf { it.minutes })
        Spacer(Modifier.height(14.dp))
        val markers = buildList {
            if (o.input.taskStartMin > 0) add(Marker(o.input.taskStartMin.toFloat(), "start", Tw.muted))
            add(Marker(o.input.taskEndMin.toFloat(), "tasks done", Tw.cyan))
            o.input.minutesToCharger?.let { if (it != o.input.taskEndMin) add(Marker(it.toFloat(), "charger", Tw.amber)) }
        }
        TimeChart(
            series = listOf(Series(conv.p50, Tw.red, dashed = true, width = 2.dp), Series(twin.p50, Tw.green)),
            band = Band(twin.p10, twin.p90, Tw.green.copy(alpha = 0.15f)),
            xMax = twin.horizonMin.toFloat(), markers = markers, hLine = o.input.reservePct.toFloat(),
        )
        Legend(listOf("BatteryTwin plan" to Tw.green, "Conventional (saver at 20%)" to Tw.red))
    }

    TwCard {
        SectionTitle("Policy · ${o.selected.size} changes", trailing = { Text("+% battery", style = MaterialTheme.typography.labelSmall, color = Tw.muted) })
        if (vm.candidateActions(o).isEmpty()) Text("No changes needed.", color = Tw.muted)
        vm.candidateActions(o).forEach { a ->
            ActionRow(vm, o, a, ctx)
        }
        if (o.plan.actions.isEmpty() && o.plan.baseline.successProb >= o.plan.targetProb)
            Text("Already above your ${(o.plan.targetProb * 100).roundToInt()}% target, so the twin changes nothing. Tick any to bank extra margin.",
                style = MaterialTheme.typography.bodySmall, color = Tw.muted, modifier = Modifier.padding(top = 6.dp))
    }

    Button(
        onClick = onStart, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Tw.cyan, contentColor = Tw.bg),
    ) {
        Icon(Icons.Rounded.RocketLaunch, null); Spacer(Modifier.width(8.dp))
        Text(if (missionActive) "Replace current mission" else "Start mission", fontWeight = FontWeight.SemiBold)
    }
    Text("Mission mode applies the automatic changes, samples every 30 s, warns you if reality drifts from the forecast, and restores your settings at the end.",
        style = MaterialTheme.typography.bodySmall, color = Tw.muted)
}

@Composable
private fun CompareTable(conv: SimResult, base: SimResult, twin: SimResult, taskMin: Int) {
    val rows = listOf(
        Triple("Success chance", { r: SimResult -> pct(r.successProb) }, true),
        Triple("Level at the end", { r: SimResult -> "${r.medianLevelAtTaskEnd.roundToInt()}%" }, false),
        Triple("Tasks completed", { r: SimResult -> "${(100.0 * r.medianTaskMinutesDone / taskMin.coerceAtLeast(1)).roundToInt()}%" }, false),
    )
    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(Tw.surface2).padding(12.dp)) {
        Row {
            Spacer(Modifier.weight(1.3f))
            Text("No action", style = MaterialTheme.typography.labelSmall, color = Tw.muted, modifier = Modifier.weight(1f))
            Text("Conventional", style = MaterialTheme.typography.labelSmall, color = Tw.red, modifier = Modifier.weight(1f))
            Text("Twin", style = MaterialTheme.typography.labelSmall, color = Tw.green, modifier = Modifier.weight(1f))
        }
        rows.forEach { (label, f, _) ->
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = Tw.muted, modifier = Modifier.weight(1.3f))
                Text(f(base), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(f(conv), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text(f(twin), style = MaterialTheme.typography.labelLarge, color = Tw.green, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ActionRow(vm: TwinViewModel, o: PlanOutcome, a: PolicyAction, ctx: Context) {
    val on = a in o.selected
    val ready = vm.executor.isReady(a)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = on, onCheckedChange = { vm.toggleAction(a) },
            colors = CheckboxDefaults.colors(checkedColor = Tw.green, checkmarkColor = Tw.bg))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                Pill(if (a.mode == ActionMode.AUTO) "auto" else "guided", if (a.mode == ActionMode.AUTO) Tw.cyan else Tw.violet)
            }
            Text(a.detail, style = MaterialTheme.typography.bodySmall, color = Tw.muted)
            if (on && a.mode == ActionMode.AUTO && !ready) {
                OutlinedButton(onClick = { vm.executor.permissionIntent(a)?.let { launch(ctx, it) } }, modifier = Modifier.padding(top = 4.dp)) {
                    Text("Allow BatteryTwin to change this", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (on && a.mode == ActionMode.GUIDED) vm.executor.guideIntent(a)?.let { intent ->
                TextButton(onClick = { launch(ctx, intent) }) { Text("Open setting", style = MaterialTheme.typography.labelMedium, color = Tw.violet) }
            }
        }
        Text("+%.1f".format(vm.savedPct(o, a)), style = MaterialTheme.typography.labelLarge, color = if (on) Tw.green else Tw.muted)
    }
}

private fun launch(ctx: Context, i: Intent) {
    runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
