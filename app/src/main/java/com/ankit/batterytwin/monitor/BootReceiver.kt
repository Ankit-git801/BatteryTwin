package com.ankit.batterytwin.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ankit.batterytwin.BatteryTwinApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as BatteryTwinApp
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (app.settings.current().monitoring) TwinMonitorService.start(context)
            } finally {
                pending.finish()
            }
        }
    }
}
