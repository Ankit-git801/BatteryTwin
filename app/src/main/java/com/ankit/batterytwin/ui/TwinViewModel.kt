package com.ankit.batterytwin.ui

import android.app.Application
import android.os.BatteryManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ankit.batterytwin.BatteryTwinApp
import com.ankit.batterytwin.data.MissionManager
import com.ankit.batterytwin.data.MissionRecord
import com.ankit.batterytwin.data.Sample
import com.ankit.batterytwin.data.TwinModel
import com.ankit.batterytwin.data.TwinSettings
import com.ankit.batterytwin.engine.Activity
import com.ankit.batterytwin.engine.BacktestResult
import com.ankit.batterytwin.engine.Conditions
import com.ankit.batterytwin.engine.NetworkKind
import com.ankit.batterytwin.engine.Optimizer
import com.ankit.batterytwin.engine.PlanInput
import com.ankit.batterytwin.engine.PolicyAction
import com.ankit.batterytwin.engine.PolicyPlan
import com.ankit.batterytwin.engine.Segment
import com.ankit.batterytwin.engine.SimResult
import com.ankit.batterytwin.engine.Simulator
import com.ankit.batterytwin.monitor.TwinMonitorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Editable workload plan. */
data class PlanDraft(
    val segments: List<Segment> = Templates.all.first().segments,
    val startDelayMin: Int = 0,
    val autoCharger: Boolean = true,
    val chargerHours: Float = 4f,
    val network: NetworkKind = NetworkKind.LTE,
    val brightness: Float = 0.6f,
    val tempC: Float = 28f,
    val targetProb: Float = 0.9f,
    val reservePct: Int = 5,
)

data class Template(val name: String, val segments: List<Segment>)

object Templates {
    val all = listOf(
        Template("Nav + camera + video · 90 min", listOf(Segment(Activity.NAVIGATION, 90, with = listOf(Activity.CAMERA, Activity.VIDEO_RECORDING)))),
        Template("Road trip day", listOf(
            Segment(Activity.NAVIGATION, 120), Segment(Activity.CAMERA, 30), Segment(Activity.MUSIC, 90),
            Segment(Activity.NAVIGATION, 90), Segment(Activity.VIDEO_RECORDING, 20))),
        Template("Event coverage", listOf(Segment(Activity.VIDEO_RECORDING, 45), Segment(Activity.CAMERA, 60), Segment(Activity.BROWSING, 30))),
        Template("Commute + calls", listOf(Segment(Activity.NAVIGATION, 40), Segment(Activity.VOICE_CALL, 30), Segment(Activity.VIDEO_STREAMING, 40))),
        Template("Gaming session", listOf(Segment(Activity.GAMING, 120))),
        Template("Hotspot for laptop", listOf(Segment(Activity.HOTSPOT, 180))),
    )
}

data class PlanOutcome(
    val input: PlanInput,
    val plan: PolicyPlan,
    /** Actions the user kept switched on; twinCustom is the simulation for that exact set. */
    val selected: Set<PolicyAction>,
    val twinCustom: SimResult,
)

data class Insights(
    val backtest: BacktestResult?,
    val byActivity: List<Triple<Activity, Double, Int>>,
    val topApps: List<Triple<String, Double, Int>>,
    val levelHistory: FloatArray,
    val historyMinutes: Int,
)

class TwinViewModel(app: Application) : AndroidViewModel(app) {
    private val a = app as BatteryTwinApp

    val latest: StateFlow<Sample?> = a.db.samples().observeLatest().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val sampleCount: StateFlow<Int> = a.db.samples().observeCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val settings: StateFlow<TwinSettings> = a.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, TwinSettings())
    val activeMission: StateFlow<MissionRecord?> = a.db.missions().observeActive().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val missions: StateFlow<List<MissionRecord>> = a.db.missions().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _model = MutableStateFlow<TwinModel?>(null)
    val model = _model.asStateFlow()
    private val _forecast = MutableStateFlow<SimResult?>(null)
    val forecast = _forecast.asStateFlow()
    private val _draft = MutableStateFlow(PlanDraft())
    val draft = _draft.asStateFlow()
    private val _outcome = MutableStateFlow<PlanOutcome?>(null)
    val outcome = _outcome.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _insights = MutableStateFlow<Insights?>(null)
    val insights = _insights.asStateFlow()
    private val _missionSamples = MutableStateFlow<List<Sample>>(emptyList())
    val missionSamples = _missionSamples.asStateFlow()

    init {
        viewModelScope.launch {
            while (true) {
                refreshModel()
                delay(60_000)
            }
        }
        viewModelScope.launch {
            activeMission.collectLatest { m ->
                if (m == null) _missionSamples.value = emptyList()
                else a.db.samples().observeSince(m.startTs).collect { _missionSamples.value = it }
            }
        }
    }

    fun chargeTimeRemainingMin(): Int? {
        val bm = getApplication<Application>().getSystemService(BatteryManager::class.java)
        val ms = runCatching { bm.computeChargeTimeRemaining() }.getOrDefault(-1L)
        return if (ms > 0) (ms / 60_000).toInt() else null
    }

    fun refreshModel() {
        viewModelScope.launch {
            val m = withContext(Dispatchers.IO) { a.repo.model() }
            _model.value = m
            val s = latest.value
            val act = s?.let { runCatching { Activity.valueOf(it.activity) }.getOrNull() } ?: Activity.STANDBY
            val cond = Conditions(
                brightness = s?.brightness?.takeIf { it >= 0 }?.toDouble() ?: 0.5,
                network = if (s?.network == 1) NetworkKind.WIFI else NetworkKind.LTE,
                tempC = m.battery.tempC,
            )
            // "If you carry on like this": current activity for 20 minutes, then this user's normal life, 24 h.
            val input = PlanInput(m.battery, listOf(Segment(act, 20, cond)), 0, 24 * 60, reservePct = 0.0)
            _forecast.value = withContext(Dispatchers.Default) { Simulator.simulate(input, emptySet(), m.calibration, runs = 300) }
        }
    }

    fun updateDraft(f: (PlanDraft) -> PlanDraft) { _draft.update(f); _outcome.value = null }

    fun applyTemplate(t: Template) = updateDraft { it.copy(segments = t.segments) }

    fun runPlan() {
        val d = _draft.value
        if (d.segments.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            val m = withContext(Dispatchers.IO) { a.repo.model() }
            _model.value = m
            val cond = Conditions(d.brightness.toDouble(), d.network, d.tempC.toDouble())
            val segs = d.segments.map { it.copy(conditions = cond) }
            val charger = m.charge.medianMinutes?.takeIf { d.autoCharger } ?: (d.chargerHours * 60).toInt()
            val input = PlanInput(m.battery, segs, d.startDelayMin, charger, d.reservePct.toDouble())
            val plan = withContext(Dispatchers.Default) { Optimizer.plan(input, m.calibration, d.targetProb.toDouble()) }
            _outcome.value = PlanOutcome(input, plan, plan.actions.toSet(), plan.twin)
            _busy.value = false
        }
    }

    fun toggleAction(action: PolicyAction) {
        val o = _outcome.value ?: return
        val sel = if (action in o.selected) o.selected - action else o.selected + action
        viewModelScope.launch {
            val cal = _model.value?.calibration ?: return@launch
            val res = withContext(Dispatchers.Default) { Simulator.simulate(o.input, sel, cal) }
            _outcome.value = o.copy(selected = sel, twinCustom = res)
        }
    }

    /** All actions applicable to the current plan, chosen ones first. */
    fun candidateActions(o: PlanOutcome): List<PolicyAction> {
        val applicable = PolicyAction.entries.filter { a -> o.input.segments.any { a.appliesTo(it) } }
        return o.plan.actions + applicable.filter { it !in o.plan.actions }
    }

    fun savedPct(o: PlanOutcome, action: PolicyAction): Double {
        val cal = _model.value?.calibration ?: return 0.0
        return Optimizer.savedPct(o.input, cal, o.selected + action, action)
    }

    fun startMission(onDone: () -> Unit) {
        val o = _outcome.value ?: return
        viewModelScope.launch {
            val plan = o.plan.copy(actions = o.selected.toList(), twin = o.twinCustom)
            a.missions.start(o.input.segments, o.input.startDelayMin, plan, o.input.battery.levelPct)
            TwinMonitorService.poke(getApplication())
            onDone()
        }
    }

    fun endMission() {
        viewModelScope.launch {
            val m = a.db.missions().active() ?: return@launch
            val lvl = a.reader.readBattery().level
            if (System.currentTimeMillis() >= m.endTs - 5 * 60_000L) a.missions.finish(m, lvl) else a.missions.cancel(m)
        }
    }

    /** Load the remaining part of the active mission into the planner, from the current battery level. */
    fun replanFromMission(): Boolean {
        val m = activeMission.value ?: return false
        val (segs, delayMin) = MissionManager.decode(m.planJson)
        val elapsed = ((System.currentTimeMillis() - m.startTs) / 60_000).toInt() - delayMin
        val remaining = mutableListOf<Segment>()
        var t = 0
        for (s in segs) {
            val left = (t + s.minutes - maxOf(elapsed, 0)).coerceAtMost(s.minutes)
            if (left > 0) remaining += s.copy(minutes = left)
            t += s.minutes
        }
        if (remaining.isEmpty()) return false
        _draft.update { it.copy(segments = remaining, startDelayMin = maxOf(0, -elapsed)) }
        runPlan()
        return true
    }

    fun loadInsights() {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val samples = a.db.samples().since(now - 14 * 86_400_000L)
                val m = a.repo.model()
                val scale = m.calibration.sensorScale
                val byAct = m.calibration.perActivity.entries
                    .filter { it.value.samples >= 3 }
                    .map { Triple(it.key, it.value.meanMw, it.value.samples) }
                    .sortedByDescending { it.second }
                // Energy per app: power x time until the next sample (capped at 5 minutes).
                val perApp = mutableMapOf<String, Pair<Double, Int>>()
                for (i in 0 until samples.size - 1) {
                    val s = samples[i]
                    val pkg = s.foregroundPkg ?: continue
                    val p = s.powerMw ?: continue
                    if (s.charging) continue
                    val dt = (samples[i + 1].ts - s.ts).coerceAtMost(300_000L)
                    val e = p * scale * dt / 3_600_000.0
                    val prev = perApp[pkg] ?: (0.0 to 0)
                    perApp[pkg] = (prev.first + e) to (prev.second + (dt / 60_000).toInt())
                }
                val capMwh = m.capacityMah * 3.87
                val apps = perApp.entries.sortedByDescending { it.value.first }.take(8)
                    .map { Triple(a.reader.appLabel(it.key), it.value.first / capMwh * 100.0, it.value.second) }
                val day = samples.filter { it.ts >= now - 86_400_000L }
                val start = day.firstOrNull()?.ts ?: now
                val mins = ((now - start) / 60_000).toInt().coerceAtLeast(1)
                val hist = FloatArray(mins / 5 + 1) { Float.NaN }
                for (s in day) hist[((s.ts - start) / 300_000L).toInt().coerceIn(0, hist.size - 1)] = s.level
                var last = hist.firstOrNull { !it.isNaN() } ?: 0f
                for (i in hist.indices) { if (hist[i].isNaN()) hist[i] = last else last = hist[i] }
                Insights(a.repo.backtest(), byAct, apps, hist, mins)
            }
            _insights.value = res
        }
    }

    fun setMonitoring(on: Boolean) {
        viewModelScope.launch {
            a.settings.update { it.copy(monitoring = on) }
            if (on) TwinMonitorService.start(getApplication()) else TwinMonitorService.stop(getApplication())
        }
    }

    fun updateSettings(f: (TwinSettings) -> TwinSettings) {
        viewModelScope.launch { a.settings.update(f); refreshModel() }
    }

    fun clearData() {
        viewModelScope.launch(Dispatchers.IO) {
            a.db.samples().clear(); a.db.charges().clear(); a.db.missions().clear()
            withContext(Dispatchers.Main) { refreshModel() }
        }
    }

    /** Writes every sample of the last 30 days to a CSV in the cache dir (shared through the FileProvider). */
    suspend fun exportCsv(): java.io.File = withContext(Dispatchers.IO) {
        val dir = java.io.File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
        val f = java.io.File(dir, "batterytwin_telemetry.csv")
        val rows = a.db.samples().since(System.currentTimeMillis() - 30 * 86_400_000L)
        f.bufferedWriter().use { w ->
            w.write("timestamp,level_pct,charging,current_ua,voltage_mv,temp_c,charge_counter_uah,screen_on,brightness,network,foreground_app,activity,power_mw\n")
            for (r in rows) {
                w.write("${r.ts},${r.level},${r.charging},${r.currentUa ?: ""},${r.voltageMv},${r.tempC},${r.chargeCounterUah ?: ""},${r.screenOn},${r.brightness},${r.network},${r.foregroundPkg ?: ""},${r.activity},${r.powerMw ?: ""}\n")
            }
        }
        f
    }

    val executor get() = a.executor
    val reader get() = a.reader
}
