package com.ankit.batterytwin.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

data class BatteryState(
    val levelPct: Double,
    /** Full usable capacity in mWh at the current state of health. */
    val capacityMwh: Double,
    val tempC: Double = 25.0,
)

/** What the user wants to do, and when they can charge next. */
data class PlanInput(
    val battery: BatteryState,
    val segments: List<Segment>,
    /** Minutes from now until the first task starts (the phone lives its normal background life until then). */
    val startDelayMin: Int = 0,
    /** Minutes from now until the next charging opportunity, or null if unknown (horizon = end of tasks). */
    val minutesToCharger: Int? = null,
    val reservePct: Double = 5.0,
) {
    val taskStartMin: Int get() = startDelayMin
    val taskEndMin: Int get() = startDelayMin + segments.sumOf { it.minutes }
    val horizonMin: Int get() = maxOf(taskEndMin, minutesToCharger ?: 0).coerceIn(1, MAX_HORIZON)

    companion object { const val MAX_HORIZON = 48 * 60 }
}

data class SimResult(
    val horizonMin: Int,
    val taskStartMin: Int,
    val taskEndMin: Int,
    val chargerMin: Int?,
    /** Battery level percentiles at every minute 0..horizon (empty when trajectories were not requested). */
    val p10: FloatArray,
    val p50: FloatArray,
    val p90: FloatArray,
    /** Probability that the battery stays above the reserve until every task is done. */
    val successProb: Double,
    /** Probability that the phone is still alive (> 1%) when the charger is reached. */
    val reachChargerProb: Double,
    val medianLevelAtTaskEnd: Double,
    /** Median number of task minutes completed before the reserve is hit. */
    val medianTaskMinutesDone: Int,
    /** Minute at which the median trajectory reaches 0%, or null. */
    val medianDepletionMin: Int?,
    /** Average power over the horizon (median run), mW. */
    val meanPowerMw: Double,
    val conventional: Boolean,
)

/**
 * Monte-Carlo battery digital twin. Every run draws how much hungrier or leaner than expected each activity is
 * on this occasion (log-normal around the calibrated mean, spread = learned coefficient of variation) and
 * how much of the nominal capacity is really usable, then integrates power minute by minute.
 */
object Simulator {
    const val CONVENTIONAL_SAVER_AT = 20.0

    fun simulate(
        input: PlanInput,
        actions: Set<PolicyAction>,
        cal: Calibration,
        conventional: Boolean = false,
        runs: Int = 400,
        seed: Int = 42,
        trajectories: Boolean = true,
    ): SimResult {
        val h = input.horizonMin
        // Timeline: index of segment active at each minute, -1 = normal background life.
        val timeline = IntArray(h) { -1 }
        var t = input.startDelayMin
        input.segments.forEachIndexed { i, s ->
            for (m in 0 until s.minutes) if (t + m in 0 until h) timeline[t + m] = i
            t += s.minutes
        }
        val segs = input.segments
        val applied = if (conventional) emptySet() else actions
        val segPower = DoubleArray(segs.size) { PowerModel.segmentPowerMw(segs[it], applied, cal) }
        val segSaver = DoubleArray(segs.size) { PowerModel.segmentPowerMw(segs[it], setOf(PolicyAction.BATTERY_SAVER), cal) }
        val bg = backgroundPower(cal, applied, input.battery.tempC)
        val bgSaver = backgroundPower(cal, setOf(PolicyAction.BATTERY_SAVER), input.battery.tempC)
        val segSigma = DoubleArray(segs.size) { sigmaOf(cal.cvFor(segs[it].activity)) }
        val bgSigma = sigmaOf(0.3)

        val rnd = Random(seed)
        val levels = if (trajectories) Array(runs) { FloatArray(h + 1) } else emptyArray()
        var success = 0
        var reach = 0
        val endLevels = DoubleArray(runs)
        val taskDone = IntArray(runs)
        val energies = DoubleArray(runs)
        val taskMinutes = segs.sumOf { it.minutes }
        val tempFactor = PowerModel.tempCapacityFactor(input.battery.tempC)

        for (r in 0 until runs) {
            val segMul = DoubleArray(segs.size) { logNormal(rnd, segSigma[it]) }
            // Same activity type behaves alike inside one run (same app, same signal) -> share the draw.
            for (i in segs.indices) for (j in 0 until i) if (segs[j].activity == segs[i].activity) { segMul[i] = segMul[j]; break }
            val bgMul = logNormal(rnd, bgSigma)
            val cap = input.battery.capacityMwh * tempFactor * (1.0 + 0.04 * gaussian(rnd)).coerceIn(0.85, 1.1)
            var level = input.battery.levelPct
            var saverOn = conventional && level <= CONVENTIONAL_SAVER_AT
            var ok = true
            var done = 0
            var energy = 0.0
            if (trajectories) levels[r][0] = level.toFloat()
            for (m in 0 until h) {
                val si = timeline[m]
                val p = if (si >= 0) {
                    (if (saverOn) segSaver[si] else segPower[si]) * segMul[si]
                } else {
                    (if (saverOn) bgSaver else bg) * bgMul
                }
                energy += p / 60.0
                level -= p / 60.0 / cap * 100.0
                if (level < 0) level = 0.0
                if (conventional && !saverOn && level <= CONVENTIONAL_SAVER_AT) saverOn = true
                if (si >= 0) {
                    if (level <= input.reservePct) ok = false
                    if (ok) done++
                }
                if (m + 1 == input.taskEndMin) endLevels[r] = level
                if (trajectories) levels[r][m + 1] = level.toFloat()
            }
            if (input.taskEndMin >= h) endLevels[r] = level
            if (taskMinutes == 0) endLevels[r] = level
            if (ok) success++
            val chargerOk = input.minutesToCharger == null || level > 1.0
            if (chargerOk) reach++
            taskDone[r] = done
            energies[r] = energy
        }

        var p10 = FloatArray(0)
        var p50 = FloatArray(0)
        var p90 = FloatArray(0)
        var depletion: Int? = null
        if (trajectories) {
            p10 = FloatArray(h + 1); p50 = FloatArray(h + 1); p90 = FloatArray(h + 1)
            val col = FloatArray(runs)
            for (m in 0..h) {
                for (r in 0 until runs) col[r] = levels[r][m]
                col.sort()
                p10[m] = col[(runs * 0.1).toInt().coerceAtMost(runs - 1)]
                p50[m] = col[runs / 2]
                p90[m] = col[(runs * 0.9).toInt().coerceAtMost(runs - 1)]
                if (depletion == null && p50[m] <= 0.5f) depletion = m
            }
        }
        return SimResult(
            horizonMin = h,
            taskStartMin = input.taskStartMin,
            taskEndMin = input.taskEndMin,
            chargerMin = input.minutesToCharger,
            p10 = p10, p50 = p50, p90 = p90,
            successProb = success.toDouble() / runs,
            reachChargerProb = reach.toDouble() / runs,
            medianLevelAtTaskEnd = endLevels.sorted()[runs / 2],
            medianTaskMinutesDone = taskDone.sorted()[runs / 2],
            medianDepletionMin = depletion,
            meanPowerMw = energies.sorted()[runs / 2] * 60.0 / h,
            conventional = conventional,
        )
    }

    /** The user's normal mixed usage between tasks, adjusted by actions that also affect background life. */
    fun backgroundPower(cal: Calibration, actions: Set<PolicyAction>, tempC: Double): Double {
        val ref = Segment(Activity.STANDBY, 1, Conditions(tempC = tempC))
        val base = PowerModel.segmentPowerMw(ref, emptySet(), Calibration.DEFAULT)
        val withActions = PowerModel.segmentPowerMw(ref, actions.filter { it.onlyFor == null }.toSet(), Calibration.DEFAULT)
        return cal.backgroundMw * (withActions / base)
    }

    private fun sigmaOf(cv: Double) = sqrt(ln(1 + cv * cv))

    /** Log-normal multiplier with mean 1. */
    private fun logNormal(rnd: Random, sigma: Double): Double = exp(sigma * gaussian(rnd) - sigma * sigma / 2)

    private fun gaussian(rnd: Random): Double {
        // Box-Muller
        val u1 = rnd.nextDouble().coerceAtLeast(1e-12)
        val u2 = rnd.nextDouble()
        return sqrt(-2.0 * ln(u1)) * kotlin.math.cos(2 * Math.PI * u2)
    }
}
