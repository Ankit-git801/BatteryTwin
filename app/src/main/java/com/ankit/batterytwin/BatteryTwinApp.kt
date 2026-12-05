package com.ankit.batterytwin

import android.app.Application
import com.ankit.batterytwin.data.AppDatabase
import com.ankit.batterytwin.data.MissionManager
import com.ankit.batterytwin.data.SettingsStore
import com.ankit.batterytwin.data.TwinRepository
import com.ankit.batterytwin.monitor.BatteryReader
import com.ankit.batterytwin.policy.PolicyExecutor

class BatteryTwinApp : Application() {
    val db by lazy { AppDatabase.get(this) }
    val settings by lazy { SettingsStore(this) }
    val reader by lazy { BatteryReader(this) }
    val repo by lazy { TwinRepository(db, settings, reader) }
    val executor by lazy { PolicyExecutor(this, settings) }
    val missions by lazy { MissionManager(repo, executor) }
}
