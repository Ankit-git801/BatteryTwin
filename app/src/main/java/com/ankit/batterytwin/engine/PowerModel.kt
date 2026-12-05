package com.ankit.batterytwin.engine

/** Hardware sub-systems the twin models separately, so policies can target exactly the part they save on. */
enum class Component { DISPLAY, CPU, GPU, GPS, CAMERA, MEDIA_CODEC, CELL_RADIO, WIFI_RADIO, AUDIO, STANDBY }

enum class NetworkKind(val label: String, val radioFactor: Double) {
    WIFI("Wi-Fi", 0.7),
    LTE("4G", 1.0),
    NR5G("5G", 1.3),
    WEAK("Weak signal", 1.8),
}

/**
 * Workload types. Component draws are reference values in mW for a typical 2023-25 Android phone at
 * 50% brightness, on 4G, at 25 °C. They are the prior of the model; [Calibration] replaces them with what
 * this particular phone actually draws once it has telemetry.
 */
enum class Activity(val label: String, val screenOn: Boolean, val parts: Map<Component, Double>) {
    STANDBY("Standby (screen off)", false, mapOf(Component.STANDBY to 60.0, Component.CELL_RADIO to 40.0)),
    READING("Reading / messaging", true, mapOf(Component.DISPLAY to 450.0, Component.CPU to 200.0, Component.CELL_RADIO to 150.0)),
    BROWSING("Social / browsing", true, mapOf(Component.DISPLAY to 550.0, Component.CPU to 450.0, Component.CELL_RADIO to 300.0)),
    NAVIGATION("Navigation", true, mapOf(Component.DISPLAY to 600.0, Component.CPU to 500.0, Component.GPU to 250.0, Component.GPS to 350.0, Component.CELL_RADIO to 350.0)),
    CAMERA("Camera (photos)", true, mapOf(Component.DISPLAY to 600.0, Component.CPU to 700.0, Component.GPU to 200.0, Component.CAMERA to 900.0)),
    VIDEO_RECORDING("Video recording", true, mapOf(Component.DISPLAY to 600.0, Component.CPU to 800.0, Component.CAMERA to 1000.0, Component.MEDIA_CODEC to 600.0)),
    VIDEO_STREAMING("Video streaming", true, mapOf(Component.DISPLAY to 600.0, Component.CPU to 300.0, Component.MEDIA_CODEC to 150.0, Component.CELL_RADIO to 500.0, Component.AUDIO to 100.0)),
    MUSIC("Music (screen off)", false, mapOf(Component.STANDBY to 80.0, Component.CPU to 80.0, Component.AUDIO to 120.0, Component.CELL_RADIO to 120.0)),
    GAMING("Gaming", true, mapOf(Component.DISPLAY to 650.0, Component.CPU to 1300.0, Component.GPU to 1400.0, Component.AUDIO to 100.0)),
    VOICE_CALL("Voice call", false, mapOf(Component.STANDBY to 80.0, Component.CPU to 120.0, Component.AUDIO to 120.0, Component.CELL_RADIO to 500.0)),
    VIDEO_CALL("Video call", true, mapOf(Component.DISPLAY to 600.0, Component.CPU to 800.0, Component.CAMERA to 700.0, Component.MEDIA_CODEC to 300.0, Component.CELL_RADIO to 700.0, Component.AUDIO to 100.0)),
    HOTSPOT("Hotspot", false, mapOf(Component.STANDBY to 100.0, Component.CPU to 150.0, Component.CELL_RADIO to 900.0, Component.WIFI_RADIO to 600.0));

    val referenceMw: Double get() = parts.values.sum()

    companion object {
        /** Activities a user can put into a plan. */
        val plannable = entries.toList()
    }
}

/** Environmental conditions for a plan segment. */
data class Conditions(
    val brightness: Double = 0.5,
    val network: NetworkKind = NetworkKind.LTE,
    val tempC: Double = 25.0,
)

/**
 * One block of a user's intended workload. [with] lists activities running at the same time as [activity]
 * (e.g. navigation while recording video).
 */
data class Segment(
    val activity: Activity,
    val minutes: Int,
    val conditions: Conditions = Conditions(),
    val with: List<Activity> = emptyList(),
) {
    val activities: List<Activity> get() = (listOf(activity) + with).distinct()

    /**
     * Component draw of everything running together. Hardware that is shared (screen, radio, camera) is counted
     * once at the highest demand; processors add up partially because concurrent work shares their idle cost.
     */
    val parts: Map<Component, Double>
        get() {
            val acts = activities
            if (acts.size == 1) return activity.parts
            val out = mutableMapOf<Component, Double>()
            for (c in Component.entries) {
                val v = acts.mapNotNull { it.parts[c] }
                if (v.isEmpty()) continue
                val max = v.max()
                out[c] = if (c == Component.CPU || c == Component.GPU || c == Component.MEDIA_CODEC) max + 0.35 * (v.sum() - max) else max
            }
            // Screen-off activities combined with screen-on ones: standby floor is covered by the awake SoC.
            if (acts.any { it.screenOn }) out.remove(Component.STANDBY)
            return out
        }

    val label: String get() = activities.joinToString(" + ") { it.label }
}

/** Can the app change this setting itself, or does it only guide the user to it. */
enum class ActionMode { AUTO, GUIDED }

/**
 * A device-behaviour change the twin can recommend. [cut] maps a component to the fraction of its power that
 * remains after the action (0.7 = 30% saving). [uxCost] is a rough 0..3 "how much does the user feel it".
 */
enum class PolicyAction(
    val label: String,
    val detail: String,
    val mode: ActionMode,
    val uxCost: Double,
    val cut: Map<Component, Double>,
    val onlyFor: Set<Activity>? = null,
    val onlyNetwork: NetworkKind? = null,
) {
    DIM_SCREEN("Dim screen to 30%", "Display is the largest single consumer while the screen is on.", ActionMode.AUTO, 1.0,
        mapOf(Component.DISPLAY to 0.65)),
    SHORT_TIMEOUT("Screen timeout 15 s", "Cuts screen-on time between interactions.", ActionMode.AUTO, 0.5,
        mapOf(Component.DISPLAY to 0.92), onlyFor = setOf(Activity.READING, Activity.BROWSING, Activity.CAMERA)),
    QUIET_NOTIFICATIONS("Priority-only notifications", "Fewer wake-ups and screen turn-ons during the task.", ActionMode.AUTO, 1.5,
        mapOf(Component.STANDBY to 0.8, Component.DISPLAY to 0.96, Component.CELL_RADIO to 0.95)),
    PAUSE_SYNC("Pause background sync", "Stops account sync (mail, contacts, drive) until the task ends.", ActionMode.AUTO, 1.0,
        mapOf(Component.STANDBY to 0.75, Component.CELL_RADIO to 0.85)),
    BATTERY_SAVER("System battery saver", "Caps CPU boost and background work system-wide.", ActionMode.GUIDED, 2.0,
        mapOf(Component.CPU to 0.8, Component.GPU to 0.85, Component.STANDBY to 0.8, Component.CELL_RADIO to 0.9, Component.DISPLAY to 0.95)),
    DARK_THEME("Dark theme", "OLED pixels showing black use almost no power.", ActionMode.GUIDED, 0.5,
        mapOf(Component.DISPLAY to 0.85)),
    REFRESH_60HZ("Refresh rate 60 Hz", "High refresh rates make the display pipeline and GPU work harder.", ActionMode.GUIDED, 1.0,
        mapOf(Component.DISPLAY to 0.9, Component.GPU to 0.9)),
    PREFER_4G("Prefer 4G over 5G", "5G modems draw noticeably more in mixed coverage.", ActionMode.GUIDED, 1.0,
        mapOf(Component.CELL_RADIO to 0.78), onlyNetwork = NetworkKind.NR5G),
    OFFLINE_MAPS("Download offline maps", "Navigation without streaming map tiles.", ActionMode.GUIDED, 1.0,
        mapOf(Component.CELL_RADIO to 0.45), onlyFor = setOf(Activity.NAVIGATION)),
    GPS_SAVER("GPS battery-saving accuracy", "Uses network-assisted location between fixes.", ActionMode.GUIDED, 2.0,
        mapOf(Component.GPS to 0.65), onlyFor = setOf(Activity.NAVIGATION)),
    VIDEO_720P("Record at 720p / 30 fps", "Smaller frames for the sensor, ISP and encoder.", ActionMode.GUIDED, 2.0,
        mapOf(Component.MEDIA_CODEC to 0.6, Component.CAMERA to 0.85, Component.CPU to 0.9), onlyFor = setOf(Activity.VIDEO_RECORDING, Activity.VIDEO_CALL)),
    STREAM_LOW_RES("Stream at 480p", "Less data over the radio and less decoding.", ActionMode.GUIDED, 1.5,
        mapOf(Component.CELL_RADIO to 0.6, Component.MEDIA_CODEC to 0.8), onlyFor = setOf(Activity.VIDEO_STREAMING)),
    GAME_30FPS("Game at 30 fps", "Halves the frames the GPU renders.", ActionMode.GUIDED, 2.5,
        mapOf(Component.GPU to 0.6, Component.CPU to 0.8), onlyFor = setOf(Activity.GAMING));

    fun appliesTo(seg: Segment): Boolean {
        if (onlyFor != null && seg.activities.none { it in onlyFor }) return false
        if (onlyNetwork != null && seg.conditions.network != onlyNetwork) return false
        val parts = seg.parts
        return cut.keys.any { parts.containsKey(it) }
    }
}

/**
 * Power of a segment in mW given conditions, applied actions and the phone-specific calibration.
 */
object PowerModel {
    fun segmentPowerMw(
        seg: Segment,
        actions: Set<PolicyAction>,
        cal: Calibration = Calibration.DEFAULT,
    ): Double {
        var total = 0.0
        val c = seg.conditions
        for ((comp, base) in seg.parts) {
            var p = base
            when (comp) {
                // Display power grows roughly linearly with brightness: 0.4x at 0%, 1.0x at 50%, 1.6x at 100%.
                Component.DISPLAY -> p *= 0.4 + 1.2 * c.brightness.coerceIn(0.0, 1.0)
                // On Wi-Fi the data budget moves to the cheaper Wi-Fi radio; 5G / weak signal cost more.
                Component.CELL_RADIO -> p *= c.network.radioFactor
                else -> Unit
            }
            for (a in actions) {
                if (!a.appliesTo(seg)) continue
                val keep = a.cut[comp] ?: continue
                // Dimming has no effect when the user already runs a dim screen.
                p *= if (a == PolicyAction.DIM_SCREEN) dimKeep(c.brightness) else keep
            }
            total += p
        }
        // Hot batteries waste more energy as heat and phones throttle less efficiently.
        if (c.tempC > 40) total *= 1.08
        return total * calibrationFactor(seg, cal)
    }

    /** Calibration factor of a (possibly concurrent) segment, weighted by each activity's reference power. */
    fun calibrationFactor(seg: Segment, cal: Calibration): Double {
        val acts = seg.activities
        if (acts.size == 1) return cal.factorFor(seg.activity)
        val w = acts.sumOf { it.referenceMw }
        return acts.sumOf { cal.factorFor(it) * it.referenceMw } / w
    }

    /** Fraction of display power kept when brightness is reduced from [b] to 30%. */
    fun dimKeep(b: Double): Double {
        val target = 0.3
        if (b <= target) return 1.0
        return (0.4 + 1.2 * target) / (0.4 + 1.2 * b)
    }

    /** Usable capacity shrinks in the cold. */
    fun tempCapacityFactor(tempC: Double): Double = when {
        tempC < 0 -> 0.75
        tempC < 10 -> 0.88
        else -> 1.0
    }
}
