package com.ankit.batterytwin.data

import com.ankit.batterytwin.engine.Activity
import com.ankit.batterytwin.engine.Backtester
import com.ankit.batterytwin.engine.BacktestResult
import com.ankit.batterytwin.engine.BatteryState
import com.ankit.batterytwin.engine.Calibration
import com.ankit.batterytwin.engine.ChargeForecast
import com.ankit.batterytwin.engine.ChargePredictor
import com.ankit.batterytwin.engine.Point
import com.ankit.batterytwin.monitor.BatteryReader

/** Everything the twin has learned about this phone, recomputed from telemetry on demand. */
data class TwinModel(
    val calibration: Calibration,
    val capacityMah: Double,
    val capacitySource: String,
    val battery: BatteryState,
    val charge: ChargeForecast,
    val samples: Int,
    val hoursOfData: Double,
)

class TwinRepository(
    val db: AppDatabase,
    val settings: SettingsStore,
    val reader: BatteryReader,
) {
    companion object {
        const val NOMINAL_V = 3.87
        const val DEFAULT_MAH = 5000.0
        private const val DAY = 86_400_000L
    }

    suspend fun capacityMah(): Pair<Double, String> {
        val s = settings.current()
        if (s.capacityMah > 0) return s.capacityMah.toDouble() to "Entered by you"
        val full = reader.fullChargeUah()
        if (full > 500_000) return full / 1000.0 to "Measured by the coulomb counter"
        return DEFAULT_MAH to "Default (set yours in Settings)"
    }

    private fun Sample.toPoint() = Point(ts, level.toDouble(), charging, powerMw?.toDouble(),
        runCatching { Activity.valueOf(activity) }.getOrDefault(Activity.BROWSING))

    /**
     * Correction for the current sensor: compare the energy the sensor says left the battery with the energy the
     * level drop implies, over long uninterrupted discharge windows.
     */
    fun sensorScale(samples: List<Sample>, capacityMwh: Double): Double {
        val ratios = mutableListOf<Double>()
        var i = 0
        while (i < samples.size) {
            var j = i
            var energy = 0.0
            while (j + 1 < samples.size && !samples[j + 1].charging && samples[j + 1].ts - samples[j].ts < 10 * 60_000L) {
                val p = samples[j].powerMw
                if (p != null) energy += p * (samples[j + 1].ts - samples[j].ts) / 3_600_000.0
                j++
                val drop = samples[i].level - samples[j].level
                if (drop >= 4 && samples[j].ts - samples[i].ts >= 90 * 60_000L) {
                    if (energy > 0) ratios += (drop / 100.0 * capacityMwh) / energy
                    break
                }
            }
            i = j + 1
        }
        if (ratios.size < 2) return 1.0
        return ratios.sorted()[ratios.size / 2].coerceIn(0.3, 3.0)
    }

    suspend fun model(): TwinModel {
        val now = System.currentTimeMillis()
        val samples = db.samples().since(now - 14 * DAY)
        val (mah, src) = capacityMah()
        val capMwh = mah * NOMINAL_V
        val scale = sensorScale(samples, capMwh)
        val points = samples.filter { !it.charging && it.powerMw != null }
            .map { runCatching { Activity.valueOf(it.activity) }.getOrDefault(Activity.BROWSING) to it.powerMw!! * scale }
        // Background power = average of everything outside planned missions.
        val bg = samples.filter { !it.charging }.mapNotNull { it.powerMw?.times(scale)?.toDouble() }
            .takeIf { it.size >= 30 }?.average()
        val cal = Calibration.learn(points.map { it.first to it.second.toDouble() }, scale, bg)
        val raw = reader.readBattery()
        val battery = BatteryState(raw.level.toDouble(), capMwh, raw.tempC.toDouble())
        val charges = db.charges().all()
        val first = db.samples().firstTs() ?: now
        val forecast = ChargePredictor.forecast(charges.map { it.startTs }, minOf(first, charges.firstOrNull()?.startTs ?: now), now)
        return TwinModel(cal, mah, src, battery, forecast, samples.size, (now - first) / 3_600_000.0)
    }

    suspend fun backtest(horizonMin: Int = 60): BacktestResult? {
        val now = System.currentTimeMillis()
        val samples = db.samples().since(now - 14 * DAY)
        val (mah, _) = capacityMah()
        val scale = sensorScale(samples, mah * NOMINAL_V)
        val pts = samples.map { s -> s.toPoint().let { p -> p.copy(powerMw = p.powerMw?.times(scale)) } }
        return Backtester.run(pts, mah * NOMINAL_V, horizonMin)
    }

    suspend fun recordSample(s: Sample) {
        db.samples().insert(s)
        val open = db.charges().open()
        if (s.charging && open == null) {
            db.charges().insert(ChargeSession(startTs = s.ts, startLevel = s.level, plugType = s.plugType))
        } else if (!s.charging && open != null) {
            db.charges().update(open.copy(endTs = s.ts, endLevel = s.level))
        }
    }

    suspend fun pruneOld() = db.samples().prune(System.currentTimeMillis() - 30 * DAY)
}
