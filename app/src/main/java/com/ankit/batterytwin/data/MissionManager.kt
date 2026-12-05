package com.ankit.batterytwin.data

import com.ankit.batterytwin.engine.Activity
import com.ankit.batterytwin.engine.Conditions
import com.ankit.batterytwin.engine.NetworkKind
import com.ankit.batterytwin.engine.PolicyAction
import com.ankit.batterytwin.engine.PolicyPlan
import com.ankit.batterytwin.engine.Segment
import com.ankit.batterytwin.policy.PolicyExecutor
import org.json.JSONArray
import org.json.JSONObject

/** Starts, tracks and closes missions: a plan the user committed to, with the twin's policy applied. */
class MissionManager(private val repo: TwinRepository, private val executor: PolicyExecutor) {

    suspend fun start(segments: List<Segment>, startDelayMin: Int, plan: PolicyPlan, level: Double): Long {
        repo.db.missions().active()?.let { cancel(it) }
        val now = System.currentTimeMillis()
        val startTs = now + startDelayMin * 60_000L
        val endTs = startTs + segments.sumOf { it.minutes } * 60_000L
        executor.apply(plan.actions)
        // Store the predicted median every 5 minutes from *now* so it can be overlaid on reality.
        val curve = plan.twin.p50.filterIndexed { i, _ -> i % 5 == 0 }.joinToString(",") { "%.2f".format(java.util.Locale.US, it) }
        return repo.db.missions().insert(
            MissionRecord(
                createdTs = now, startTs = now, endTs = endTs,
                planJson = encode(segments, startDelayMin),
                actionsJson = JSONArray(plan.actions.map { it.name }).toString(),
                startLevel = level.toFloat(),
                predictedEndLevel = plan.twin.medianLevelAtTaskEnd.toFloat(),
                predictedSuccess = plan.twin.successProb.toFloat(),
                conventionalSuccess = plan.conventional.successProb.toFloat(),
                predictedCurve = curve,
            )
        )
    }

    suspend fun finish(m: MissionRecord, level: Float) {
        executor.restore()
        repo.db.missions().update(m.copy(state = 1, actualEndLevel = level, finishedTs = System.currentTimeMillis()))
    }

    suspend fun cancel(m: MissionRecord) {
        executor.restore()
        repo.db.missions().update(m.copy(state = 2, finishedTs = System.currentTimeMillis()))
    }

    companion object {
        fun encode(segments: List<Segment>, delay: Int): String = JSONObject().apply {
            put("delay", delay)
            put("segments", JSONArray(segments.map {
                JSONObject().put("a", it.activity.name).put("m", it.minutes)
                    .put("b", it.conditions.brightness).put("n", it.conditions.network.name).put("t", it.conditions.tempC)
                    .put("w", JSONArray(it.with.map { a -> a.name }))
            }))
        }.toString()

        fun decode(json: String): Pair<List<Segment>, Int> {
            val o = JSONObject(json)
            val arr = o.getJSONArray("segments")
            val segs = (0 until arr.length()).map { i ->
                val s = arr.getJSONObject(i)
                val w = s.optJSONArray("w") ?: JSONArray()
                Segment(Activity.valueOf(s.getString("a")), s.getInt("m"),
                    Conditions(s.getDouble("b"), NetworkKind.valueOf(s.getString("n")), s.getDouble("t")),
                    (0 until w.length()).map { Activity.valueOf(w.getString(it)) })
            }
            return segs to o.optInt("delay", 0)
        }

        fun actions(json: String): List<PolicyAction> {
            val a = JSONArray(json)
            return (0 until a.length()).mapNotNull { runCatching { PolicyAction.valueOf(a.getString(it)) }.getOrNull() }
        }

        fun curve(s: String): FloatArray = if (s.isBlank()) FloatArray(0) else s.split(",").map { it.toFloat() }.toFloatArray()
    }
}
