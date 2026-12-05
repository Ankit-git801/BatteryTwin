package com.ankit.batterytwin.engine

import kotlin.math.sqrt

/** Learned statistics for one activity on this device. */
data class ActivityStats(val meanMw: Double, val cv: Double, val samples: Int)

/**
 * Phone-specific correction of the reference power model, learned from telemetry.
 *
 * Learned means are blended with the prior so one noisy sample cannot swing the forecast:
 *   learned = (n * observed + k * prior) / (n + k)
 */
data class Calibration(
    val perActivity: Map<Activity, ActivityStats>,
    /** Ratio observed/prior averaged over every activity with data; used for activities never observed. */
    val globalFactor: Double,
    /** Correction applied to the raw current sensor (some OEMs report mA, others are off by a constant). */
    val sensorScale: Double,
    /** Background (non-task) power while the user lives normally, from history. */
    val backgroundMw: Double,
) {
    fun factorFor(a: Activity): Double {
        val s = perActivity[a] ?: return globalFactor
        val n = s.samples.toDouble()
        val blended = (n * s.meanMw + PRIOR_WEIGHT * a.referenceMw * globalFactor) / (n + PRIOR_WEIGHT)
        return blended / a.referenceMw
    }

    fun cvFor(a: Activity): Double = perActivity[a]?.takeIf { it.samples >= 10 }?.cv?.coerceIn(0.08, 0.6) ?: DEFAULT_CV

    val observedActivities: Int get() = perActivity.count { it.value.samples >= 10 }

    companion object {
        const val PRIOR_WEIGHT = 20.0
        const val DEFAULT_CV = 0.22
        val DEFAULT = Calibration(emptyMap(), 1.0, 1.0, 350.0)

        /**
         * @param points (activity, measured mW) pairs from discharging samples, already corrected by [sensorScale].
         */
        fun learn(points: List<Pair<Activity, Double>>, sensorScale: Double, backgroundMw: Double?): Calibration {
            val groups = points.filter { it.second in 10.0..15000.0 }.groupBy({ it.first }, { it.second })
            val stats = groups.mapValues { (_, v) ->
                val m = v.average()
                val sd = sqrt(v.sumOf { (it - m) * (it - m) } / v.size.coerceAtLeast(1))
                ActivityStats(m, if (m > 0) sd / m else DEFAULT_CV, v.size)
            }
            var wSum = 0.0
            var rSum = 0.0
            for ((a, s) in stats) {
                if (s.samples < 5) continue
                rSum += s.samples * (s.meanMw / a.referenceMw)
                wSum += s.samples
            }
            val global = if (wSum > 0) (rSum / wSum).coerceIn(0.4, 2.5) else 1.0
            return Calibration(stats, global, sensorScale, backgroundMw ?: (350.0 * global))
        }
    }
}
