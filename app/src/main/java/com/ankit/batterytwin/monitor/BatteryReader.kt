package com.ankit.batterytwin.monitor

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import com.ankit.batterytwin.data.Sample
import com.ankit.batterytwin.engine.Activity
import kotlin.math.abs

/**
 * Reads the physical battery and the context around it (screen, brightness, network, foreground app, camera,
 * microphone, audio) and classifies what the user is doing right now.
 */
class BatteryReader(private val context: Context) {
    private val bm = context.getSystemService(BatteryManager::class.java)
    private val pm = context.getSystemService(PowerManager::class.java)
    private val am = context.getSystemService(AudioManager::class.java)
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val prefs = context.getSharedPreferences("reader", Context.MODE_PRIVATE)

    @Volatile var cameraInUse = false
        private set
    private val camerasBusy = mutableSetOf<String>()
    private val cameraCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) { synchronized(camerasBusy) { camerasBusy += cameraId; cameraInUse = true } }
        override fun onCameraAvailable(cameraId: String) { synchronized(camerasBusy) { camerasBusy -= cameraId; cameraInUse = camerasBusy.isNotEmpty() } }
    }
    private var cameraRegistered = false

    fun startCameraWatch() {
        if (cameraRegistered) return
        runCatching {
            context.getSystemService(CameraManager::class.java)
                .registerAvailabilityCallback(cameraCallback, Handler(Looper.getMainLooper()))
            cameraRegistered = true
        }
    }

    fun stopCameraWatch() {
        if (!cameraRegistered) return
        runCatching { context.getSystemService(CameraManager::class.java).unregisterAvailabilityCallback(cameraCallback) }
        cameraRegistered = false
    }

    data class Raw(
        val level: Float, val charging: Boolean, val plugType: Int, val currentUa: Long?, val voltageMv: Int,
        val tempC: Float, val chargeCounterUah: Long?, val health: Int,
    )

    fun readBattery(): Raw {
        val i: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plug = i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val voltage = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 3850) ?: 3850
        val temp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 250) ?: 250) / 10f
        val health = i?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0) ?: 0
        val charging = plug != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val intLevel = if (lvl >= 0 && scale > 0) lvl * 100f / scale else bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).toFloat()

        val cc = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).takeIf { it > 0 && it != Long.MIN_VALUE }
        val rawCur = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).takeIf { it != Long.MIN_VALUE && it != 0L }
        val currentUa = rawCur?.let { normalizeCurrent(it) }

        // Sub-percent level from the coulomb counter: learn the full-charge counter, then divide.
        var fine = intLevel
        if (cc != null && intLevel >= 5) {
            val estFull = cc / (intLevel / 100.0)
            val prev = prefs.getFloat("full_uah", 0f).toDouble()
            val full = if (prev <= 0) estFull else prev * 0.98 + estFull * 0.02
            prefs.edit().putFloat("full_uah", full.toFloat()).apply()
            fine = (cc / full * 100.0).toFloat().coerceIn(intLevel - 1f, intLevel + 1f).coerceIn(0f, 100f)
        }
        // Some OEMs (e.g. Realme/OPPO) report whole volts in the broadcast. Prefer the kernel's mV value then,
        // and fall back to a typical Li-ion open-circuit curve.
        val mv = if (voltage >= 1000) voltage else sysfsVoltageMv() ?: (3500 + 7 * intLevel).toInt()
        return Raw(fine, charging, plug, currentUa, mv, temp, cc, health)
    }

    /**
     * Devices disagree on units (µA vs mA) and on sign. We remember the largest magnitude ever seen: real µA
     * readings of a phone with its screen on are > 50 000, so a device that never exceeds that reports mA.
     * Result is always "positive = current leaving the battery" in microamps.
     */
    private fun normalizeCurrent(raw: Long): Long {
        val mag = abs(raw)
        val maxSeen = maxOf(prefs.getLong("max_abs_cur", 0L), mag)
        prefs.edit().putLong("max_abs_cur", maxSeen).apply()
        return if (maxSeen < 30_000L) mag * 1000 else mag
    }

    private fun sysfsVoltageMv(): Int? = runCatching {
        val v = java.io.File("/sys/class/power_supply/battery/voltage_now").readText().trim().toLong()
        when { v > 1_000_000 -> (v / 1000).toInt(); v in 2500..5000 -> v.toInt(); else -> null }
    }.getOrNull()

    /** Learned full-charge counter in µAh (0 if the device has no coulomb counter). */
    fun fullChargeUah(): Double = prefs.getFloat("full_uah", 0f).toDouble()

    fun screenBrightness(): Float = runCatching {
        val v = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        // Learn the device's scale: the largest value ever seen, rounded up to a known OEM range.
        val seen = maxOf(prefs.getInt("max_bright", 0), v).also { prefs.edit().putInt("max_bright", it).apply() }
        val max = listOf(255, 1023, 2047, 4095, 8191, 16383, 20439, 32767).firstOrNull { it >= seen } ?: seen
        (v / max.toFloat()).coerceIn(0f, 1f)
    }.getOrDefault(-1f)

    fun network(): Int {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return 0
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 1
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 2
            else -> 0
        }
    }

    fun hasUsageAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private var lastFg: String? = null

    /** Package currently in the foreground, from usage events (needs Usage access). */
    fun foregroundPackage(): String? {
        if (!hasUsageAccess()) return null
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 6 * 60 * 60_000L, now)
        val e = UsageEvents.Event()
        var pkg = lastFg
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) pkg = e.packageName
        }
        lastFg = pkg
        return pkg
    }

    fun sample(): Sample {
        val b = readBattery()
        val screenOn = pm.isInteractive
        val fg = if (screenOn) foregroundPackage() else null
        val activity = classify(screenOn, fg)
        val power = if (!b.charging && b.currentUa != null) b.currentUa * b.voltageMv / 1_000_000f else null
        return Sample(
            ts = System.currentTimeMillis(),
            level = b.level,
            charging = b.charging,
            plugType = b.plugType,
            currentUa = b.currentUa,
            voltageMv = b.voltageMv,
            tempC = b.tempC,
            chargeCounterUah = b.chargeCounterUah,
            screenOn = screenOn,
            brightness = if (screenOn) screenBrightness() else -1f,
            network = network(),
            foregroundPkg = fg,
            activity = activity.name,
            powerMw = power,
        )
    }

    /** Multi-signal context classifier. */
    fun classify(screenOn: Boolean, fg: String?): Activity {
        val mode = am.mode
        val inCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
        val recording = runCatching { am.activeRecordingConfigurations.isNotEmpty() }.getOrDefault(false)
        if (!screenOn) return when {
            inCall -> Activity.VOICE_CALL
            am.isMusicActive -> Activity.MUSIC
            else -> Activity.STANDBY
        }
        if (cameraInUse) return when {
            mode == AudioManager.MODE_IN_COMMUNICATION -> Activity.VIDEO_CALL
            recording -> Activity.VIDEO_RECORDING
            else -> Activity.CAMERA
        }
        if (inCall) return Activity.VOICE_CALL
        return classifyApp(fg)
    }

    fun classifyApp(pkg: String?): Activity {
        if (pkg == null) return Activity.BROWSING
        if (pkg == context.packageName) return Activity.READING
        val p = pkg.lowercase()
        val byName = when {
            listOf("youtube", "netflix", "hotstar", "primevideo", "amazon.avod", "mxplayer", "jiocinema", "vlc", "zee5", "sonyliv").any { it in p } -> Activity.VIDEO_STREAMING
            listOf("maps", "waze", "navigation", "rapido", "olacabs", "ubercab").any { it in p } -> Activity.NAVIGATION
            listOf("whatsapp", "telegram", "messag", "android.gm", "outlook", "kindle", "docs", "notes", "reader").any { it in p } -> Activity.READING
            listOf("instagram", "facebook", "twitter", "snapchat", "reddit", "chrome", "browser", "linkedin").any { it in p } -> Activity.BROWSING
            listOf("pubg", "bgmi", "freefire", "callofduty", "genshin", "clashofclans", "game").any { it in p } -> Activity.GAMING
            else -> null
        }
        if (byName != null) return byName
        val info = runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.getOrNull() ?: return Activity.BROWSING
        return when (info.category) {
            ApplicationInfo.CATEGORY_GAME -> Activity.GAMING
            ApplicationInfo.CATEGORY_VIDEO -> Activity.VIDEO_STREAMING
            ApplicationInfo.CATEGORY_MAPS -> Activity.NAVIGATION
            ApplicationInfo.CATEGORY_SOCIAL -> Activity.BROWSING
            ApplicationInfo.CATEGORY_NEWS, ApplicationInfo.CATEGORY_PRODUCTIVITY -> Activity.READING
            ApplicationInfo.CATEGORY_IMAGE -> Activity.BROWSING
            else -> Activity.BROWSING
        }
    }

    fun appLabel(pkg: String): String = runCatching {
        val pmgr = context.packageManager
        pmgr.getApplicationLabel(pmgr.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg.substringAfterLast('.'))
}
