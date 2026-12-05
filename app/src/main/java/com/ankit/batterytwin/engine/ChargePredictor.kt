package com.ankit.batterytwin.engine

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.exp

data class ChargeForecast(
    /** Minutes from now until the next charge is more likely than not to have started. Null = not enough history. */
    val medianMinutes: Int?,
    /** Probability that a charge starts within 1, 2, 4, 8, 12 hours. */
    val withinHours: List<Pair<Int, Double>>,
    /** Charge-start rate for each hour of the day (0..23), events per day. */
    val hourlyRate: DoubleArray,
    val sessionsUsed: Int,
    val weekly: Boolean,
)

/**
 * Learns when the user usually plugs in. Charge starts are modelled as a Poisson process whose rate depends on
 * the hour of the week (or hour of the day when there is less than a week of history), estimated from past
 * plug-in events. Survival over the next hours gives the time-to-next-charge distribution.
 */
object ChargePredictor {
    fun forecast(
        chargeStarts: List<Long>,
        historyStartTs: Long,
        nowTs: Long,
        tz: TimeZone = TimeZone.getDefault(),
    ): ChargeForecast {
        val spanDays = ((nowTs - historyStartTs) / 86_400_000.0).coerceAtLeast(1.0)
        val weekly = spanDays >= 7 && chargeStarts.size >= 10
        val bins = if (weekly) 168 else 24
        val counts = DoubleArray(bins)
        val cal = Calendar.getInstance(tz)
        for (ts in chargeStarts) counts[binOf(cal, ts, weekly)] += 1.0
        val exposures = if (weekly) spanDays / 7.0 else spanDays
        // Laplace-style smoothing so unseen hours keep a small non-zero chance.
        val total = chargeStarts.size
        val prior = if (total == 0) 0.0 else total / exposures / bins
        val rate = DoubleArray(bins) { (counts[it] + 0.5 * prior) / (exposures + 0.5) }

        val hourly = DoubleArray(24)
        if (weekly) for (b in 0 until 168) hourly[b % 24] += rate[b] / 7.0 else for (b in 0 until 24) hourly[b] = rate[b]

        if (total < 3) return ChargeForecast(null, emptyList(), hourly, total, weekly)

        // Walk forward minute by minute (in 10-minute steps) accumulating hazard.
        var survival = 1.0
        var median: Int? = null
        val checkpoints = listOf(1, 2, 4, 8, 12)
        val within = mutableListOf<Pair<Int, Double>>()
        val step = 10
        var m = 0
        while (m <= 48 * 60) {
            if (median == null && survival <= 0.5) median = m
            val hrs = m / 60
            if (m % 60 == 0 && hrs in checkpoints) within += hrs to (1 - survival)
            val rph = rate[binOf(cal, nowTs + m * 60_000L, weekly)] // events per hour-slot occurrence
            survival *= exp(-rph * step / 60.0)
            m += step
        }
        return ChargeForecast(median, within, hourly, total, weekly)
    }

    private fun binOf(cal: Calendar, ts: Long, weekly: Boolean): Int {
        cal.timeInMillis = ts
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return if (weekly) ((cal.get(Calendar.DAY_OF_WEEK) - 1) * 24 + hour) else hour
    }
}
