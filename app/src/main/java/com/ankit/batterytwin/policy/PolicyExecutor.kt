package com.ankit.batterytwin.policy

import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import com.ankit.batterytwin.data.SettingsStore
import com.ankit.batterytwin.engine.ActionMode
import com.ankit.batterytwin.engine.PolicyAction

/**
 * Applies the twin's policy to the real device. AUTO actions are changed directly (and the original values saved
 * so they are restored when the mission ends); GUIDED actions open the right system screen for the user.
 */
class PolicyExecutor(private val context: Context, private val store: SettingsStore) {
    private val cr get() = context.contentResolver
    private val nm get() = context.getSystemService(NotificationManager::class.java)

    fun canWriteSettings() = Settings.System.canWrite(context)
    fun hasDndAccess() = nm.isNotificationPolicyAccessGranted

    /** Is the permission needed for this AUTO action granted? */
    fun isReady(a: PolicyAction): Boolean = when (a) {
        PolicyAction.DIM_SCREEN, PolicyAction.SHORT_TIMEOUT -> canWriteSettings()
        PolicyAction.QUIET_NOTIFICATIONS -> hasDndAccess()
        else -> true
    }

    fun permissionIntent(a: PolicyAction): Intent? = when (a) {
        PolicyAction.DIM_SCREEN, PolicyAction.SHORT_TIMEOUT ->
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
        PolicyAction.QUIET_NOTIFICATIONS -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        else -> null
    }

    fun guideIntent(a: PolicyAction): Intent? = when (a) {
        PolicyAction.BATTERY_SAVER -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        PolicyAction.DARK_THEME, PolicyAction.REFRESH_60HZ -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
        PolicyAction.PREFER_4G -> Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS)
        PolicyAction.GPS_SAVER -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        PolicyAction.OFFLINE_MAPS -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
        PolicyAction.VIDEO_720P -> Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)
        else -> null
    }

    /** Applies every AUTO action whose permission is granted. Returns the ones actually applied. */
    suspend fun apply(actions: Collection<PolicyAction>): List<PolicyAction> {
        val done = mutableListOf<PolicyAction>()
        for (a in actions) {
            if (a.mode != ActionMode.AUTO || !isReady(a)) continue
            val ok = runCatching {
                when (a) {
                    PolicyAction.DIM_SCREEN -> {
                        saveOnce("brightness_mode", Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0))
                        val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
                        saveOnce("brightness", cur)
                        // OEM brightness scales differ (255, 1023, 2047, Realme uses ~20k), so dim relative to now.
                        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (cur * 0.45).toInt().coerceAtLeast(1))
                        android.util.Log.i("BatteryTwin", "dim: $cur -> ${(cur * 0.45).toInt()}")
                    }
                    PolicyAction.SHORT_TIMEOUT -> {
                        saveOnce("timeout", Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 30000))
                        Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 15000)
                    }
                    PolicyAction.QUIET_NOTIFICATIONS -> {
                        saveOnce("dnd", nm.currentInterruptionFilter)
                        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                    }
                    PolicyAction.PAUSE_SYNC -> {
                        saveOnce("sync", if (ContentResolver.getMasterSyncAutomatically()) 1 else 0)
                        ContentResolver.setMasterSyncAutomatically(false)
                    }
                    else -> Unit
                }
            }.isSuccess
            if (ok) done += a
        }
        return done
    }

    private suspend fun saveOnce(key: String, value: Int) {
        if (!store.hasOriginal(key)) store.saveOriginal(key, value.toString())
    }

    /** Puts every setting the twin changed back to what the user had. */
    suspend fun restore() {
        val orig = store.popOriginals()
        runCatching {
            orig["brightness"]?.toIntOrNull()?.let { if (canWriteSettings()) Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, it) }
            orig["brightness_mode"]?.toIntOrNull()?.let { if (canWriteSettings()) Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, it) }
            orig["timeout"]?.toIntOrNull()?.let { if (canWriteSettings()) Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, it) }
            orig["dnd"]?.toIntOrNull()?.let { if (hasDndAccess()) nm.setInterruptionFilter(it) }
            orig["sync"]?.toIntOrNull()?.let { ContentResolver.setMasterSyncAutomatically(it == 1) }
        }
    }
}
