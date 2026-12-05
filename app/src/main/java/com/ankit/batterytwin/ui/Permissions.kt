package com.ankit.batterytwin.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.ankit.batterytwin.BatteryTwinApp

data class Perm(val title: String, val why: String, val granted: Boolean, val intent: Intent?, val runtime: String? = null, val essential: Boolean = false)

object Permissions {
    fun all(c: Context): List<Perm> {
        val app = c.applicationContext as BatteryTwinApp
        val pkg = Uri.parse("package:${c.packageName}")
        val list = mutableListOf<Perm>()
        if (Build.VERSION.SDK_INT >= 33) {
            list += Perm("Notifications", "Shows sync status and mission alerts.",
                ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
                null, runtime = Manifest.permission.POST_NOTIFICATIONS, essential = true)
        }
        list += Perm("Usage access", "Lets the twin know which app is on screen, to learn per-app drain.",
            app.reader.hasUsageAccess(), Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), essential = true)
        val pm = c.getSystemService(PowerManager::class.java)
        list += Perm("Run in background", "Keeps telemetry flowing when the app is closed.",
            pm.isIgnoringBatteryOptimizations(c.packageName),
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
        list += Perm("Modify system settings", "Needed to dim the screen and shorten the timeout during missions.",
            Settings.System.canWrite(c), Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg))
        list += Perm("Do Not Disturb access", "Needed for priority-only notifications during missions.",
            app.executor.hasDndAccess(), Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        return list
    }

    fun missingEssential(c: Context) = all(c).any { it.essential && !it.granted }
}
