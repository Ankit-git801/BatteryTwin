package com.ankit.batterytwin.engine

import java.util.Calendar
import kotlin.math.abs

/** A light view of a telemetry sample, so the engine stays free of Android / Room types. */
data class Point(val ts: Long, val level: Double, val charging: Boolean, val powerMw: Double?, val activity: Activity)

data class BacktestResult(
    val cases: Int,
    val horizonMin: Int,
    /** Mean absolute error in battery percentage points of the "current-rate extrapolation" baseline. */
    val linearMae: Double,
    /** Mean absolute error of the digital twin. */
    val twinMae: Double,
    /** Per-case (actual, linear, twin) levels, for plotting. */
    val samples: List<Triple<Double, Double, Double>>,
)

/**
 * Replays recorded history: at many past moments, both predictors forecast the level [horizonMin] minutes ahead
 * using only data before that moment; the prediction is compared to what really happened.
 *
 * - Linear baseline: what a conventional battery estimator does, i.e. extrapolate the drain rate of the last
 *   15 minutes.
 * - Twin: power of the current activity for the next 15 minutes, then this user's learned hour-of-day power
 *   profile, integrated against the learned capacity.
 */
object Backtester {
    fun run(points: List<Point>, capacityMwh: Double, horizonMin: Int = 60, maxCases: Int = 200): BacktestResult? {
        if (points.size < 30 || capacityMwh <= 0) return null
        val cal = Calendar.getInstance()
        val hm = horizonMin * 60_000L
        val lookback = 15 * 60_000L
        val results = mutableListOf<Triple<Double, Double, Double>>()
        var lastCaseTs = 0L
        var startIdx = 0
        for (i in points.indices) {
            val p = points[i]
            if (p.charging || p.ts - lastCaseTs < 20 * 60_000L) continue
            while (startIdx < i && points[startIdx].ts < p.ts - lookback) startIdx++
            val back = points[startIdx]
            if (p.ts - back.ts < 10 * 60_000L) continue
            // Find the sample closest to p.ts + horizon, require continuous discharge in between.
            var j = i
            var broken = false
            while (j < points.size && points[j].ts < p.ts + hm) { if (points[j].charging) { broken = true; break }; j++ }
            if (broken || j >= points.size) continue
            if (points[j].ts - (p.ts + hm) > 5 * 60_000L) continue
            if ((i until j).any { points[it + 1].ts - points[it].ts > 10 * 60_000L }) continue
            val actual = points[j].level

            val rate = (back.level - p.level) / ((p.ts - back.ts) / 60_000.0) // %/min
            val linear = (p.level - rate * horizonMin).coerceIn(0.0, 100.0)

            val profile = hourProfile(points, p.ts, cal)
            val recent = (startIdx..i).mapNotNull { points[it].powerMw }.let { if (it.isEmpty()) null else it.average() }
            var e = 0.0
            for (m in 0 until horizonMin) {
                val pw = if (m < 15 && recent != null) recent else {
                    cal.timeInMillis = p.ts + m * 60_000L
                    profile[cal.get(Calendar.HOUR_OF_DAY)] ?: recent ?: 350.0
                }
                e += pw / 60.0
            }
            val twin = (p.level - e / capacityMwh * 100.0).coerceIn(0.0, 100.0)
            results += Triple(actual, linear, twin)
            lastCaseTs = p.ts
            if (results.size >= maxCases) break
        }
        if (results.size < 3) return null
        return BacktestResult(
            cases = results.size,
            horizonMin = horizonMin,
            linearMae = results.map { abs(it.first - it.second) }.average(),
            twinMae = results.map { abs(it.first - it.third) }.average(),
            samples = results,
        )
    }

    /** Average discharge power by hour of day using only data before [beforeTs] (no peeking at the future). */
    private fun hourProfile(points: List<Point>, beforeTs: Long, cal: Calendar): Map<Int, Double> {
        val sums = DoubleArray(24); val n = IntArray(24)
        for (q in points) {
            if (q.ts >= beforeTs) break
            val pw = q.powerMw ?: continue
            if (q.charging) continue
            cal.timeInMillis = q.ts
            val hr = cal.get(Calendar.HOUR_OF_DAY)
            sums[hr] += pw; n[hr]++
        }
        return (0 until 24).filter { n[it] >= 3 }.associateWith { sums[it] / n[it] }
    }
}
