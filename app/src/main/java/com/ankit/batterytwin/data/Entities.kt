package com.ankit.batterytwin.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One telemetry reading of the physical battery and the device context around it. */
@Entity(tableName = "samples", indices = [Index("ts")])
data class Sample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    /** Battery level in percent (0-100) with sub-percent precision when the charge counter is available. */
    val level: Float,
    val charging: Boolean,
    val plugType: Int,
    /** Instantaneous current in microamps, positive = discharging. Null if the device does not report it. */
    val currentUa: Long?,
    val voltageMv: Int,
    val tempC: Float,
    val chargeCounterUah: Long?,
    val screenOn: Boolean,
    /** Screen brightness 0..1, or -1 when unknown. */
    val brightness: Float,
    /** 0 = offline, 1 = Wi-Fi, 2 = cellular, 3 = 5G cellular. */
    val network: Int,
    val foregroundPkg: String?,
    /** Name of the [com.ankit.batterytwin.engine.Activity] the classifier assigned to this moment. */
    val activity: String,
    /** Instantaneous battery power draw in milliwatts (discharge), null when unknown. */
    val powerMw: Float?,
)

/** A period during which the phone was plugged in. */
@Entity(tableName = "charge_sessions", indices = [Index("startTs")])
data class ChargeSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startTs: Long,
    val endTs: Long? = null,
    val startLevel: Float,
    val endLevel: Float? = null,
    val plugType: Int,
)

/** A workload plan the user ran through the twin, with the forecast and (once finished) the real outcome. */
@Entity(tableName = "missions")
data class MissionRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdTs: Long,
    val startTs: Long,
    /** Planned end of the last task. */
    val endTs: Long,
    val planJson: String,
    val actionsJson: String,
    val startLevel: Float,
    val predictedEndLevel: Float,
    val predictedSuccess: Float,
    val conventionalSuccess: Float,
    /** Predicted median level every 5 minutes from startTs (comma separated). */
    val predictedCurve: String,
    val actualEndLevel: Float? = null,
    val finishedTs: Long? = null,
    /** 0 = active, 1 = completed, 2 = cancelled */
    val state: Int = 0,
)
