package com.focusproof.app.ws

import org.json.JSONArray
import org.json.JSONObject

/** Work modes understood by the laptop's focus rules (PRD F12). */
enum class WorkMode(val key: String, val title: String, val hint: String) {
    SCREEN("screen", "Screen", "Studying on a screen"),
    BOOK("book", "Book", "Reading a book"),
    WRITING("writing", "Writing", "Writing / handwriting"),
}

/** The four states the laptop can report. */
enum class FocusState(val wire: String) {
    FOCUSED("focused"),
    DRIFTING("drifting"),
    DISTRACTED("distracted"),
    BREAK("break");

    companion object {
        fun fromWire(value: String?): FocusState = when (value) {
            "focused" -> FOCUSED
            "drifting" -> DRIFTING
            "distracted" -> DISTRACTED
            "break" -> BREAK
            else -> FOCUSED
        }
    }
}

/** Payload of `{"type":"config", ...}` assembled by the phone. */
data class SessionConfig(
    val mode: WorkMode = WorkMode.SCREEN,
    val durationS: Int = 90 * 60,
    val goals: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", "config")
        put("mode", mode.key)
        put("duration_s", durationS)
        // Exactly two goal slots are shown by the laptop dashboard; drop blanks.
        put("goals", JSONArray(goals.filter { it.isNotBlank() }))
    }
}

/** Laptop's focus judge (0.2 protocol): `{"ok":bool,"verdict":...,"confidence":...,"why":...}`. */
data class Judge(
    val ok: Boolean = true,
    val verdict: String = "",
    val confidence: Double = 0.0,
    val why: String = "",
) {
    companion object {
        /** Returns null when the field is absent or not an object (fail soft). */
        fun fromJson(o: JSONObject): Judge? {
            val j = o.optJSONObject("judge") ?: return null
            return Judge(
                ok = j.optBoolean("ok", true),
                verdict = j.optString("verdict", ""),
                confidence = j.optDouble("confidence", 0.0),
                why = j.optString("why", ""),
            )
        }
    }
}

/** Parsed `{"type":"state", ...}` message. */
data class ServerState(
    val state: FocusState = FocusState.FOCUSED,
    val reason: String = "",
    val focusPercent: Double = 0.0,
    val eyePoints: List<FloatArray> = emptyList(),
    val label: String = "",
    val elapsed: Double = 0.0,
    val timeLeft: Int = 0,
    val musicPrompt: Boolean = false,
    val focusStreak: Int = 0,
    val nudge: Boolean = false,
    val nudgeKind: String = "",
    val judge: Judge? = null,
) {
    companion object {
        fun fromJson(o: JSONObject): ServerState {
            val eyes = mutableListOf<FloatArray>()
            val arr: JSONArray? = o.optJSONArray("eye_points")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val pair = arr.optJSONArray(i) ?: continue
                    // Laptop sends points normalised to the frame (0..1).
                    eyes += floatArrayOf(
                        pair.optDouble(0, 0.0).toFloat(),
                        pair.optDouble(1, 0.0).toFloat(),
                    )
                }
            }
            return ServerState(
                state = FocusState.fromWire(o.optString("state", "focused")),
                reason = o.optString("reason", ""),
                focusPercent = o.optDouble("focus_percent", 0.0),
                eyePoints = eyes,
                label = o.optString("label", ""),
                elapsed = o.optDouble("elapsed", 0.0),
                timeLeft = o.optInt("time_left", 0),
                musicPrompt = o.optBoolean("music_prompt", false),
                focusStreak = o.optInt("focus_streak", 0),
                nudge = o.optBoolean("nudge", false),
                nudgeKind = o.optString("nudge_kind", ""),
                judge = Judge.fromJson(o),
            )
        }
    }
}

/** Minimal `{"event": "...", ...}` message. */
data class FocusEvent(val name: String, val extra: JSONObject? = null) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("event", name)
        val e = extra ?: return@apply
        val it = e.keys()
        while (it.hasNext()) {
            val k = it.next()
            put(k, e.get(k))
        }
    }

    companion object {
        const val START = "start"
        const val PICKUP = "pickup"
        const val CALL = "call"
        const val CALL_END = "call_end"
        const val BREAK = "break"
        const val BREAK_END = "break_end"
        const val GOAL_DONE = "goal_done"
        const val THOUGHT = "thought"
        const val MUSIC_ANSWER = "music_answer"
        const val CANCEL = "cancel"
        const val END = "end"
    }
}

/** `focus_percent` from the laptop (it already excludes breaks/calls/link drops). */
val ServerState.focusFraction: Float
    get() = (focusPercent / 100.0).toFloat().coerceIn(0f, 1f)

/** Mirror of the laptop report JSON (used only to show the server's numbers). */
data class ServerReport(
    val focusPercent: Double,
    val durationS: Double,
    val goalsDone: Int,
    val goalsTotal: Int,
    val breakdown: Map<String, Double>,
) {
    companion object {
        fun fromJson(o: JSONObject): ServerReport? {
            if (o.optString("type") != "report") return null
            val bd = linkedMapOf<String, Double>()
            o.optJSONObject("breakdown")?.let { b ->
                val it = b.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    bd[k] = b.optDouble(k, 0.0)
                }
            }
            return ServerReport(
                focusPercent = o.optDouble("focus_percent", 0.0),
                durationS = o.optDouble("duration_s", 0.0),
                goalsDone = o.optInt("goals_done", 0),
                goalsTotal = o.optInt("goals_total", 0),
                breakdown = bd,
            )
        }
    }
}
