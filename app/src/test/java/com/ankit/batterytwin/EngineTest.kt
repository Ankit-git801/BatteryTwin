package com.ankit.batterytwin

import com.ankit.batterytwin.engine.Activity
import com.ankit.batterytwin.engine.Backtester
import com.ankit.batterytwin.engine.BatteryState
import com.ankit.batterytwin.engine.Calibration
import com.ankit.batterytwin.engine.ChargePredictor
import com.ankit.batterytwin.engine.Component
import com.ankit.batterytwin.engine.Conditions
import com.ankit.batterytwin.engine.NetworkKind
import com.ankit.batterytwin.engine.Optimizer
import com.ankit.batterytwin.engine.PlanInput
import com.ankit.batterytwin.engine.Point
import com.ankit.batterytwin.engine.PolicyAction
import com.ankit.batterytwin.engine.PowerModel
import com.ankit.batterytwin.engine.Segment
import com.ankit.batterytwin.engine.Simulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class EngineTest {
    private val cap = 5000 * 3.87 // mWh
    private val cal = Calibration.DEFAULT

    @Test fun moreDemandingPlanHasLowerSuccess() {
        val light = PlanInput(BatteryState(40.0, cap), listOf(Segment(Activity.READING, 120)))
        val heavy = PlanInput(BatteryState(40.0, cap), listOf(Segment(Activity.GAMING, 120)))
        val a = Simulator.simulate(light, emptySet(), cal)
        val b = Simulator.simulate(heavy, emptySet(), cal)
        assertTrue(a.successProb > b.successProb)
        assertTrue(a.medianLevelAtTaskEnd > b.medianLevelAtTaskEnd)
    }

    @Test fun percentilesAreOrderedAndStartAtCurrentLevel() {
        val r = Simulator.simulate(PlanInput(BatteryState(70.0, cap), listOf(Segment(Activity.NAVIGATION, 90))), emptySet(), cal)
        assertEquals(70f, r.p50[0], 0.01f)
        for (m in r.p50.indices) assertTrue(r.p10[m] <= r.p50[m] && r.p50[m] <= r.p90[m])
    }

    @Test fun energyBalanceMatchesModel() {
        // Deterministic check: a single long standby segment loses roughly power*time/capacity.
        val seg = Segment(Activity.STANDBY, 600)
        val r = Simulator.simulate(PlanInput(BatteryState(100.0, cap), listOf(seg)), emptySet(), cal, runs = 2000)
        val expected = 100 - PowerModel.segmentPowerMw(seg, emptySet()) * 10 / cap * 100
        assertEquals(expected, r.medianLevelAtTaskEnd, 1.5)
    }

    @Test fun optimizerReachesTargetWhenPossible() {
        val input = PlanInput(BatteryState(30.0, cap),
            listOf(Segment(Activity.NAVIGATION, 90, Conditions(0.9, NetworkKind.NR5G), with = listOf(Activity.VIDEO_RECORDING))),
            reservePct = 5.0)
        val plan = Optimizer.plan(input, cal, 0.9)
        assertTrue(plan.twin.successProb >= plan.baseline.successProb)
        assertTrue(plan.actions.isNotEmpty())
        assertTrue(plan.twin.successProb >= plan.conventional.successProb)
    }

    @Test fun noActionsWhenAlreadySafe() {
        val input = PlanInput(BatteryState(95.0, cap), listOf(Segment(Activity.READING, 30)))
        assertTrue(Optimizer.plan(input, cal, 0.9).actions.isEmpty())
    }

    @Test fun concurrentSegmentSharesDisplay() {
        val s = Segment(Activity.NAVIGATION, 10, with = listOf(Activity.VIDEO_RECORDING))
        assertEquals(600.0, s.parts[Component.DISPLAY]!!, 0.01)
        val sum = Activity.NAVIGATION.referenceMw + Activity.VIDEO_RECORDING.referenceMw
        assertTrue(PowerModel.segmentPowerMw(s, emptySet()) < sum)
        assertTrue(PowerModel.segmentPowerMw(s, emptySet()) > Activity.VIDEO_RECORDING.referenceMw)
    }

    @Test fun dimmingDoesNothingOnDimScreen() {
        val s = Segment(Activity.READING, 10, Conditions(brightness = 0.2))
        assertEquals(PowerModel.segmentPowerMw(s, emptySet()), PowerModel.segmentPowerMw(s, setOf(PolicyAction.DIM_SCREEN)), 1e-6)
    }

    @Test fun calibrationBlendsTowardsObservation() {
        val pts = List(200) { Activity.BROWSING to 2600.0 } // device draws 2x the reference 1300 mW
        val c = Calibration.learn(pts, 1.0, null)
        assertTrue(c.factorFor(Activity.BROWSING) in 1.8..2.0)
        assertEquals(2.0, c.globalFactor, 0.01) // unseen activities inherit the device factor
    }

    @Test fun chargePredictorFindsNightlyHabit() {
        val tz = TimeZone.getTimeZone("UTC")
        val day = 86_400_000L
        val start = 0L
        val starts = (0 until 6).map { start + it * day + 23 * 3_600_000L } // 23:00 every day
        val now = start + 6 * day + 18 * 3_600_000L // 18:00 on day 6
        val f = ChargePredictor.forecast(starts, start, now, tz)
        assertNotNull(f.medianMinutes)
        assertTrue("median=${f.medianMinutes}", f.medianMinutes!! in 240..420)
        assertNull(ChargePredictor.forecast(starts.take(2), start, now, tz).medianMinutes)
    }

    @Test fun backtestRunsOnSyntheticDischarge() {
        // Constant 1 W drain sampled every minute for 8 hours.
        val pts = (0 until 480).map { m -> Point(m * 60_000L, 100 - 1000.0 * m / 60 / cap * 100, false, 1000.0, Activity.BROWSING) }
        val r = Backtester.run(pts, cap)
        assertNotNull(r)
        assertTrue(r!!.twinMae < 1.0)
    }
}
