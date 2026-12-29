package io.github.alamo3.openblue.sound

/** Order on the wire matches MIX_KEYS in the Pi's ble_control.py. */
enum class PiMixControl(val key: String) {
    LOAD("load"), PEDAL("pedal"), CABIN("cabin"), CRUISE("cruise"),
    REGEN("regen"), LEVEL("level"), DETAIL("detail");

    fun command(percent: Int) = "set mix_$key " + (percent.coerceIn(0, 100) / 100.0)
}

/** The Pi's tone controls, in dB; order on the wire matches EQ_KEYS in the Pi's ble_control.py. */
enum class PiEqBand(val key: String) {
    BASS("bass"), MIDS("mid"), TREBLE("treble");

    fun command(db: Float) = "set eq_$key %.1f".format(java.util.Locale.US, db.coerceIn(-PI_EQ_MAX_DB, PI_EQ_MAX_DB))
}

const val PI_EQ_MAX_DB = 12f

private fun parseEq(n: org.json.JSONObject): Map<PiEqBand, Float>? {
    val values = n.optJSONArray("eq") ?: return null
    if (values.length() < PiEqBand.entries.size) return null
    return PiEqBand.entries.associateWith { band ->
        values.optDouble(band.ordinal).toFloat().takeIf { !it.isNaN() } ?: return null
    }
}

data class PiDriveMix(val enabled: Boolean, val levels: Map<PiMixControl, Int>)

private fun parseDriveMix(n: org.json.JSONObject): PiDriveMix? {
    val values = n.optJSONArray("mix") ?: return null
    if (values.length() < PiMixControl.entries.size || n.opt("real") !is Boolean) return null
    val levels = PiMixControl.entries.associateWith { control ->
        values.optInt(control.ordinal, -1).takeIf { it in 0..100 } ?: return null
    }
    return PiDriveMix(n.getBoolean("real"), levels)
}

/** The Pi's own sound engine (virtual-car-sound --native-sound), as its status reports it. */
data class PiNative(
    val gears: Boolean,
    /** The rest come from the player; null / 0 until it reports. */
    val gear: Int? = null,
    val rpm: Int = 0,
    val kmh: Float = 0f,
    val limiter: Boolean = false,
    /** The test drive's stage while one runs, else null. */
    val testDrive: String? = null,
    val underruns: Int = 0,
    val cpu: Float = 0f,
    val live: Boolean = false,
    /** Eased down for a steady cruise (cruise settle). */
    val settled: Boolean = false,
    val mix: PiDriveMix? = null,
    /** The tone controls; null from a Pi without them. */
    val eq: Map<PiEqBand, Float>? = null,
)

/** The Pi's status (once a second, and after each command). */
data class PiStatus(
    /** The sound it plays (with [native]) or its Python voice. */
    val voice: String,
    val volume: Float,
    val carLive: Boolean,
    /** Why there's no car data ("OBD dongle not found..."); null when there is, or from an older Pi. */
    val whyNoData: String? = null,
    /** The car's gear selector, P R N or D; null if the Pi doesn't know it. */
    val selector: String? = null,
    /** The last problem it reported ("" when all is well). */
    val message: String,
    /** Cruise settle on (the Pi's saved "cruise quiet"). */
    val cruiseSettle: Boolean = true,
    /**
     * With the Pi's separate Bluetooth service: what its engine is doing -- "running", or
     * systemd's word for it while it isn't reporting ("activating": starting or updating,
     * "failed", "inactive"). Null from a Pi without that service.
     */
    val engineState: String? = null,
    /** Set when the Pi plays the sound itself with the native engine: then it can be remote-controlled. */
    val native: PiNative?,
)

/** The Pi's status JSON (ble_control.py), or null if it isn't one. */
internal fun parsePiStatus(json: String): PiStatus? = runCatching {
    val o = org.json.JSONObject(json)
    val n = o.optJSONObject("nat")
    PiStatus(
        voice = o.optString("v"),
        volume = o.optDouble("vol", 1.0).toFloat(),
        carLive = o.optBoolean("car"),
        whyNoData = o.optString("why").takeIf { it.isNotEmpty() },
        selector = o.optString("sel").takeIf { it.isNotEmpty() },
        message = o.optString("msg"),
        cruiseSettle = o.optBoolean("cq", true),
        engineState = o.optString("svc").takeIf { it.isNotEmpty() },
        native = n?.let {
            PiNative(
                gears = it.optBoolean("gears", true),
                gear = if (it.has("g")) it.optInt("g") else null,
                rpm = it.optInt("rpm"),
                kmh = it.optDouble("kmh", 0.0).toFloat(),
                limiter = it.optInt("lim") != 0,
                testDrive = it.optString("td").takeIf { s -> s.isNotEmpty() },
                underruns = it.optInt("ur"),
                cpu = it.optDouble("cpu", 0.0).toFloat(),
                live = it.optInt("live") != 0,
                settled = it.optInt("cs") != 0,
                mix = parseDriveMix(it),
                eq = parseEq(it),
            )
        },
    )
}.getOrNull()
