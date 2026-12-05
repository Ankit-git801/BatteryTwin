package com.ankit.batterytwin.engine

/** The twin's recommendation for one plan. */
data class PolicyPlan(
    val actions: List<PolicyAction>,
    /** Battery percentage points each chosen action is expected to save over the horizon. */
    val savingsPct: Map<PolicyAction, Double>,
    val twin: SimResult,
    val conventional: SimResult,
    val baseline: SimResult,
    val targetProb: Double,
    val reachable: Boolean,
)

/**
 * Picks the cheapest set of behaviour changes (in user-experience cost) that lifts the probability of finishing
 * the workload above the target. Greedy on (probability gain + small level gain) / UX cost, evaluated with
 * common random numbers so differences between candidates are not Monte-Carlo noise.
 */
object Optimizer {
    fun plan(
        input: PlanInput,
        cal: Calibration,
        targetProb: Double = 0.9,
        allowed: Set<PolicyAction> = PolicyAction.entries.toSet(),
    ): PolicyPlan {
        val candidates = allowed.filter { a -> input.segments.any { a.appliesTo(it) } || a.onlyFor == null }.toMutableList()
        val chosen = mutableListOf<PolicyAction>()
        fun quick(set: Set<PolicyAction>) = Simulator.simulate(input, set, cal, runs = 160, seed = 7, trajectories = false)

        var current = quick(emptySet())
        while (current.successProb < targetProb && candidates.isNotEmpty()) {
            var best: PolicyAction? = null
            var bestScore = 0.0
            var bestRes: SimResult? = null
            for (a in candidates) {
                val res = quick((chosen + a).toSet())
                val gain = (res.successProb - current.successProb) + 0.002 * (res.medianLevelAtTaskEnd - current.medianLevelAtTaskEnd)
                val score = gain / a.uxCost
                if (score > bestScore) { bestScore = score; best = a; bestRes = res }
            }
            if (best == null || bestRes == null) break
            chosen += best
            candidates -= best
            current = bestRes
        }

        val savings = chosen.associateWith { savedPct(input, cal, chosen.toSet(), it) }
        val twin = Simulator.simulate(input, chosen.toSet(), cal)
        val baseline = Simulator.simulate(input, emptySet(), cal)
        val conventional = Simulator.simulate(input, emptySet(), cal, conventional = true)
        return PolicyPlan(
            actions = chosen,
            savingsPct = savings,
            twin = twin,
            conventional = conventional,
            baseline = baseline,
            targetProb = targetProb,
            reachable = twin.successProb >= targetProb,
        )
    }

    /** Expected battery % saved by [a] on top of the other chosen actions (deterministic, mean power). */
    fun savedPct(input: PlanInput, cal: Calibration, all: Set<PolicyAction>, a: PolicyAction): Double {
        val without = all - a
        fun energy(set: Set<PolicyAction>): Double {
            var e = 0.0
            for (s in input.segments) e += PowerModel.segmentPowerMw(s, set, cal) * s.minutes / 60.0
            val bgMin = input.horizonMin - input.segments.sumOf { it.minutes }
            e += Simulator.backgroundPower(cal, set, input.battery.tempC) * bgMin.coerceAtLeast(0) / 60.0
            return e
        }
        val cap = input.battery.capacityMwh * PowerModel.tempCapacityFactor(input.battery.tempC)
        return (energy(without) - energy(all)) / cap * 100.0
    }
}
