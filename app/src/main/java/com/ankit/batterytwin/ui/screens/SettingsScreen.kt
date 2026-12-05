package com.ankit.batterytwin.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.ankit.batterytwin.ui.Permissions
import com.ankit.batterytwin.ui.TwinViewModel
import com.ankit.batterytwin.ui.components.SectionTitle
import com.ankit.batterytwin.ui.components.TwCard
import com.ankit.batterytwin.ui.theme.Tw
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: TwinViewModel, resumeTick: Int) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val count by vm.sampleCount.collectAsState()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    var confirmClear by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)

        TwCard {
            SectionTitle("Telemetry")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Keep the twin in sync", style = MaterialTheme.typography.bodyLarge)
                    Text("$count samples stored on this phone only", style = MaterialTheme.typography.bodySmall, color = Tw.muted)
                }
                Switch(checked = s.monitoring, onCheckedChange = { vm.setMonitoring(it) })
            }
            Spacer(Modifier.height(10.dp))
            Text("Sampling interval", style = MaterialTheme.typography.bodySmall, color = Tw.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 120, 300).forEach { sec ->
                    FilterChip(selected = s.sampleSec == sec, onClick = { vm.updateSettings { it.copy(sampleSec = sec) } },
                        label = { Text(if (sec < 60) "${sec}s" else "${sec / 60} min") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Tw.green.copy(alpha = 0.2f), selectedLabelColor = Tw.green))
                }
            }
            Text("Missions always sample every 30 s; below 15% the twin slows itself down to save power.",
                style = MaterialTheme.typography.bodySmall, color = Tw.muted)
        }

        TwCard {
            SectionTitle("Battery")
            var cap by remember(s.capacityMah) { mutableStateOf(if (s.capacityMah > 0) s.capacityMah.toString() else "") }
            OutlinedTextField(
                value = cap, onValueChange = { v -> cap = v.filter { it.isDigit() }.take(5) },
                label = { Text("Design capacity (mAh), blank = auto") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { vm.updateSettings { it.copy(capacityMah = cap.toIntOrNull() ?: 0) } }) { Text("Save capacity") }
        }

        TwCard {
            SectionTitle("Permissions")
            key(resumeTick, tick) {
                val perms = Permissions.all(ctx)
                perms.forEachIndexed { i, p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (p.granted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                            tint = if (p.granted) Tw.green else Tw.muted)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.title, style = MaterialTheme.typography.bodyLarge)
                            Text(p.why, style = MaterialTheme.typography.bodySmall, color = Tw.muted)
                        }
                        if (!p.granted) TextButton(onClick = {
                            if (p.runtime != null) notifLauncher.launch(p.runtime)
                            else p.intent?.let { runCatching { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                        }) { Text("Allow") }
                    }
                    if (i < perms.lastIndex) HorizontalDivider(color = Tw.stroke)
                }
            }
        }

        TwCard {
            SectionTitle("Data")
            TextButton(onClick = {
                scope.launch {
                    val f = vm.exportCsv()
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                    val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ctx.startActivity(Intent.createChooser(send, "Export telemetry").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }) { Text("Export telemetry as CSV") }
            TextButton(onClick = { confirmClear = true }) { Text("Erase all learned data", color = Tw.red) }
        }

        TwCard {
            SectionTitle("About")
            Text("BatteryTwin 1.0", style = MaterialTheme.typography.bodyLarge)
            Text("A predictive digital twin of your phone battery. All telemetry stays on the device; no account, no network calls.",
                style = MaterialTheme.typography.bodySmall, color = Tw.muted)
        }
        Spacer(Modifier.height(8.dp))
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Erase learned data?") },
            text = { Text("Samples, charging history and missions will be deleted. The twin starts learning again from scratch.") },
            confirmButton = { TextButton(onClick = { vm.clearData(); confirmClear = false }) { Text("Erase", color = Tw.red) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}
