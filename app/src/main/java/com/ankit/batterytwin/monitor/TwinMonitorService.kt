package com.ankit.batterytwin.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.ankit.batterytwin.BatteryTwinApp
import com.ankit.batterytwin.MainActivity
import com.ankit.batterytwin.R
import com.ankit.batterytwin.data.MissionManager
import com.ankit.batterytwin.data.Sample
import com.ankit.batterytwin.engine.Activity
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * Keeps the digital twin synchronised with the physical battery: samples telemetry on a schedule (faster while a
 * mission runs, slower when the battery itself is low), records plug-in sessions, watches active missions and
 * warns when reality drifts below the forecast.
 */
class TwinMonitorService : LifecycleService() {
    private val app get() = application as BatteryTwinApp
    private var loop: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var emaPower = 0.0
    private var lastDriftAlert = 0L
    private var lastPrune = 0L

    private val events = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { wake.trySend(Unit) }
    }

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification("Starting…", null),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        app.reader.startCameraWatch()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, events, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        loop = lifecycleScope.launch { run() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        wake.trySend(Unit)
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(events) }
        app.reader.stopCameraWatch()
        loop?.cancel()
        super.onDestroy()
    }

    private suspend fun run() {
        delay(1500) // let camera availability callbacks arrive
        while (true) {
            val settings = app.settings.current()
            val s = runCatching { app.reader.sample() }.getOrNull()
            var mission = app.repo.db.missions().active()
            if (s != null) {
                app.repo.recordSample(s)
                s.powerMw?.let { emaPower = if (emaPower == 0.0) it.toDouble() else emaPower * 0.8 + it * 0.2 }
                mission = checkMission(s, mission)
                updateNotification(s, mission != null)
            }
            if (System.currentTimeMillis() - lastPrune > 86_400_000L) { app.repo.pruneOld(); lastPrune = System.currentTimeMillis() }
            // Adaptive sampling: dense during missions, sparse when our own battery is low.
            val interval = when {
                mission != null -> 30
                s != null && !s.charging && s.level < 15 -> maxOf(settings.sampleSec, 180)
                else -> settings.sampleSec
            }
            withTimeoutOrNull(interval * 1000L) { wake.receive() }
        }
    }

    private suspend fun checkMission(s: Sample, mission: com.ankit.batterytwin.data.MissionRecord?): com.ankit.batterytwin.data.MissionRecord? {
        mission ?: return null
        val now = s.ts
        if (now >= mission.endTs) {
            app.missions.finish(mission, s.level)
            val diff = s.level - mission.predictedEndLevel
            notifyAlert(
                "Mission complete at ${s.level.roundToInt()}%",
                "Twin predicted ${mission.predictedEndLevel.roundToInt()}% (error ${"%+.1f".format(diff)} pts). Your settings were restored."
            )
            return null
        }
        val curve = MissionManager.curve(mission.predictedCurve)
        val idx = ((now - mission.startTs) / 300_000L).toInt()
        if (idx in curve.indices) {
            val drift = s.level - curve[idx]
            if (drift < -4 && now - lastDriftAlert > 20 * 60_000L) {
                lastDriftAlert = now
                notifyAlert("Draining faster than planned", "You're ${(-drift).roundToInt()} pts below the twin's forecast. Open BatteryTwin to re-plan.")
            }
        }
        return mission
    }

    private fun updateNotification(s: Sample, mission: Boolean) {
        val act = runCatching { Activity.valueOf(s.activity).label }.getOrDefault(s.activity)
        val text = buildString {
            append("${s.level.roundToInt()}%")
            if (s.charging) append(" · charging") else if (emaPower > 0) append(" · ${"%.2f".format(emaPower / 1000)} W")
            append(" · $act")
            if (mission) append(" · mission active")
        }
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text, if (mission) "Mission mode" else null))
    }

    private fun buildNotification(text: String, sub: String?): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CH_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_twin)
            .setContentTitle("BatteryTwin is in sync")
            .setContentText(text)
            .setSubText(sub)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun notifyAlert(title: String, text: String) {
        val pi = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CH_ALERT)
            .setSmallIcon(R.drawable.ic_stat_twin)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify((System.currentTimeMillis() % 100000).toInt(), n) }
    }

    companion object {
        const val NOTIF_ID = 7
        const val CH_MONITOR = "monitor"
        const val CH_ALERT = "alerts"
        const val ACTION_STOP = "stop"

        fun createChannels(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_MONITOR, "Battery twin sync", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Mission alerts", NotificationManager.IMPORTANCE_HIGH))
        }

        fun start(c: Context) {
            runCatching { ContextCompat.startForegroundService(c, Intent(c, TwinMonitorService::class.java)) }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, TwinMonitorService::class.java))
        }

        /** Ask the running service to take a sample right now. */
        fun poke(c: Context) = start(c)
    }
}
