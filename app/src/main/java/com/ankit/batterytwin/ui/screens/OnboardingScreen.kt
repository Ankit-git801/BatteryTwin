package com.ankit.batterytwin.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ankit.batterytwin.ui.theme.Tw

@Composable
fun OnboardingScreen(onStart: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Text("BatteryTwin", style = MaterialTheme.typography.headlineLarge, color = Tw.green)
        Text("Don't ask \"is my battery low?\" Ask \"will it last for what I'm about to do?\"",
            style = MaterialTheme.typography.titleMedium)
        Point(Icons.Rounded.Sensors, "Mirrors your battery live", "Current, voltage, temperature, screen, network, foreground app and camera are sampled to build a model of this phone.")
        Point(Icons.Rounded.AutoGraph, "Simulates the future", "Tell it your plan. It runs hundreds of what-if futures against your charging routine and tells you the chance you'll make it.")
        Point(Icons.Rounded.Tune, "Acts before it's too late", "It picks the cheapest set of changes that gets you there, applies the ones it can, and restores everything afterwards.")
        Point(Icons.Rounded.Lock, "Private by design", "Everything stays on the phone. No account, no internet permission.")
        Spacer(Modifier.height(8.dp))
        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp)) {
            Text("Start the twin", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Point(icon: ImageVector, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = Tw.cyan, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = Tw.muted)
        }
    }
}
