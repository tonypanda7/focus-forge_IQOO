package com.focusproof.app.session

import android.app.Application
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.focusproof.app.audio.CalmTonePlayer
import com.focusproof.app.blocking.BlockedApp
import com.focusproof.app.call.StarredCallListener
import com.focusproof.app.data.Defaults
import com.focusproof.app.data.Prefs
import com.focusproof.app.dnd.DndController
import com.focusproof.app.focus.PickupDetector
import com.focusproof.app.ws.FocusEvent
import com.focusproof.app.ws.FocusSocket
import com.focusproof.app.ws.FocusState
import com.focusproof.app.ws.ServerReport
import com.focusproof.app.ws.ServerState
import com.focusproof.app.ws.SessionConfig
import com.focusproof.app.ws.WorkMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Where the user is in the flow. Simple state-based navigation. */
enum class Screen { SETUP, CONFIG, CALIBRATION, SESSION, REPORT }

enum class LinkStatus { CONNECTING, CONNECTED, RECONNECTING }

/** One goal row. */
data class Goal(val text: String, val done: Boolean = false)

data class ParkedThought(val atSeconds: Int, val text: String)

data class PausedReason(val kind: String, val label: String)

/** Everything the screens need to draw. */
data class UiState(
    val screen: Screen = Screen.SETUP,
    val wsUrl: String = Prefs.DEFAULT_WS_URL,
    val link: LinkStatus = LinkStatus.CONNECTING,
    val showQr: Boolean = false,

    // session configuration
    val mode: WorkMode = WorkMode.SCREEN,
    val durationSeconds: Int = 90 * 60,
    val goalInputs: List<String> = listOf("", ""),

    // setup toggles
    val blockedApps: Set<String> = Defaults.blockedApps,
    val starredContacts: List<String> = emptyList(),
    val dndEnabled: Boolean = true,
    val accessibilityEnabled: Boolean = false,
    val dndGranted: Boolean = false,

    // live session
    val serverState: ServerState = ServerState(),
    val sessionStarted: Boolean = false,
    val calibrationSecondsLeft: Int = 30,
    val localSecondsLeft: Int = 0,
    val localElapsed: Int = 0,
    val goals: List<Goal> = emptyList(),
    val showSelfView: Boolean = false,
    val paused: PausedReason? = null,
    val musicPromptVisible: Boolean = false,

    // results
    val serverReport: ServerReport? = null,
    val thoughts: List<ParkedThought> = emptyList(),
    val musicPlaying: Boolean = false,
    val callActive: Boolean = false,
    val pickedUpFlash: Boolean = false,
    val endedCancelled: Boolean = false,
    val toast: String? = null,
    val error: String? = null,
) {
    val focusPercent: Double
        get() = serverReport?.focusPercent ?: serverState.focusPercent

    val elapsedTotalSeconds: Int
        get() = if (serverState.elapsed > 0) serverState.elapsed.toInt() else localElapsed
}

/**
 * Single source of truth for the whole prototype. Owns the WebSocket, the
 * session clock, goals, thoughts, pickup detector, starred-call listener,
 * DND and calm music.
 *
 * The camera streamer lives in the Activity (it needs a PreviewView) and calls
 * [onFrame] for each JPEG.
 */
class SessionViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = Prefs(app)
    private val dnd = DndController(app)
    private val tone = CalmTonePlayer(app)

    private val _state = MutableStateFlow(UiState(wsUrl = prefs.wsUrl))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val socket = FocusSocket()
    private val main = Handler(Looper.getMainLooper())

    private val pickup = PickupDetector(app) { onPickupDetected() }
    private val callListener = StarredCallListener(
        app,
        onCallStart = { who -> onStarredCall(who) },
        onCallEnd = { onStarredCallEnd() },
    )

    private var clockJob: Job? = null
    private var reconnectJob: Job? = null
    private var musicRequestedAt = 0L
    private var sessionStartElapsedMs = 0L
    private var sessionDurationS = 90 * 60

    init {
        _state.update {
            it.copy(
                starredContacts = prefs.starredContacts().toList(),
                blockedApps = prefs.blockedApps(),
                dndGranted = dnd.isEnabled(),
                accessibilityEnabled = false,
            )
        }
        socket.listener = object : FocusSocket.Listener {
            override fun onConnected() = post { setLink(LinkStatus.CONNECTED) }
            override fun onDisconnected(reason: String) = post {
                setLink(if (_state.value.screen == Screen.SESSION) LinkStatus.RECONNECTING else LinkStatus.CONNECTING)
                scheduleReconnect()
            }

            override fun onHello(wsUrl: String) = post { /* server greeting */ }

            override fun onState(state: ServerState) = post { onServerState(state) }

            override fun onReport(report: ServerReport) = post {
                _state.update { it.copy(serverReport = report) }
            }

            override fun onServerMessage(text: String) = Unit
        }
        connect()
        pickup.start()
        if (prefs.callDetectionEnabled) startCallListener()
    }

    // ---------------------------------------------------------------- linking

    /**
     * Connect using the saved URL. Called once from init; reconnect while a
     * session is live is handled by [scheduleReconnect].
     */
    fun connect() {
        val url = _state.value.wsUrl
        setLink(LinkStatus.CONNECTING)
        socket.connect(url)
        // One retry shortly after launch if the laptop was not reachable yet
        // (e.g. the user toggled the hotspot).
        main.postDelayed({
            if (!socket.isConnected && _state.value.screen == Screen.SETUP) {
                socket.connect(_state.value.wsUrl)
            }
        }, RECONNECT_MS)
    }

    /** Manual "connect" button: (re)connects and retries in the background. */
    private fun retryConnectLoop() {
        reconnectJob?.cancel()
        reconnectJob = viewModelScope.launch {
            var attempts = 0
            while (isActive && attempts < MANUAL_RETRIES) {
                if (socket.isConnected) {
                    setLink(LinkStatus.CONNECTED)
                    return@launch
                }
                socket.connect(_state.value.wsUrl)
                attempts++
                delay(RECONNECT_MS)
            }
            if (!socket.isConnected) {
                _state.update { it.copy(error = "Could not reach ${hostOf(_state.value.wsUrl)}") }
            }
        }
    }

    private fun scheduleReconnect() {
        if (reconnectJob?.isActive == true) return
        reconnectJob = viewModelScope.launch {
            while (isActive) {
                delay(RECONNECT_MS)
                val screen = _state.value.screen
                if (socket.isConnected) return@launch
                if (screen == Screen.SESSION || screen == Screen.CALIBRATION) {
                    // Frames/events are cheap to retry: just try again forever.
                    socket.connect(_state.value.wsUrl)
                } else {
                    return@launch
                }
            }
        }
    }

    private fun setLink(status: LinkStatus) = _state.update { it.copy(link = status) }

    /** Updates the editable field without connecting. */
    fun setUrlDraft(url: String) = _state.update { it.copy(wsUrl = url) }

    fun updateWsUrl(url: String) {
        val normalised = normaliseUrl(url)
        _state.update { it.copy(wsUrl = normalised, error = if (normalised.isEmpty()) "Enter a ws:// URL" else null) }
        prefs.wsUrl = normalised
    }

    fun connectWithUrl(url: String) {
        updateWsUrl(url)
        val n = normaliseUrl(url)
        if (!n.startsWith("ws://") && !n.startsWith("wss://")) {
            _state.update { it.copy(error = "URL must start with ws:// or wss://") }
            return
        }
        retryConnectLoop()
    }

    /** Called by the QR scanner with the raw decoded text. */
    fun onQrScanned(text: String) {
        val url = extractWsUrl(text) ?: run {
            _state.update { it.copy(showQr = false, error = "That QR code is not a FocusProof link") }
            return
        }
        _state.update { it.copy(showQr = false, error = null) }
        connectWithUrl(url)
    }

    fun setShowQr(show: Boolean) = _state.update { it.copy(showQr = show) }

    // ---------------------------------------------------------------- config

    fun goToConfig() =
        _state.update { it.copy(screen = Screen.CONFIG, showQr = false, error = null) }

    fun backToSetup() = _state.update { it.copy(screen = Screen.SETUP) }

    fun setMode(mode: WorkMode) = _state.update { it.copy(mode = mode) }

    fun setDuration(seconds: Int) = _state.update { it.copy(durationSeconds = seconds) }

    fun setGoal(index: Int, text: String) = _state.update { s ->
        val goals = s.goalInputs.toMutableList()
        while (goals.size <= index) goals.add("")
        goals[index] = text
        s.copy(goalInputs = goals)
    }

    fun toggleBlockedApp(pkg: String) = _state.update { s ->
        val next = s.blockedApps.toMutableSet()
        if (!next.add(pkg)) next.remove(pkg)
        prefs.setBlockedApps(next)
        s.copy(blockedApps = next)
    }

    fun addStarredContact(value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) return
        val next = (prefs.starredContacts() + clean).toSet()
        prefs.setStarredContacts(next)
        callListener.setStarred(next)
        _state.update { it.copy(starredContacts = next.toList()) }
    }

    fun removeStarredContact(value: String) {
        val next = prefs.starredContacts().apply { remove(value) }
        prefs.setStarredContacts(next)
        callListener.setStarred(next)
        _state.update { it.copy(starredContacts = next.toList()) }
    }

    fun setCallDetectionEnabled(enabled: Boolean) {
        prefs.callDetectionEnabled = enabled
        if (enabled) startCallListener() else callListener.stop()
    }

    fun setDndEnabled(enabled: Boolean) = _state.update { it.copy(dndEnabled = enabled) }

    fun requestDndAccess() = dnd.requestAccess()

    fun requestAccessibility() {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }
    }

    /** Re-reads permissions granted outside the app (onResume). */
    fun refreshSystemGrants() {
        val enabled = isAccessibilityServiceEnabled()
        _state.update {
            it.copy(accessibilityEnabled = enabled, dndGranted = dnd.isEnabled())
        }
    }

    // ----------------------------------------------------------- session flow

    /** Config -> calibration (F2/F12, 30 s countdown before the session). */
    fun beginCalibration() {
        val s = _state.value
        val n = normaliseUrl(s.wsUrl)
        if (!n.startsWith("ws://") && !n.startsWith("wss://")) {
            _state.update { it.copy(error = "Connect to the laptop first") }
            return
        }
        // Reconnect early so the config/start already has a live socket.
        if (!socket.isConnected && !socket.isConnecting) retryConnectLoop()
        sessionDurationS = s.durationSeconds
        _state.update {
            it.copy(
                screen = Screen.CALIBRATION,
                calibrationSecondsLeft = CALIBRATION_SECONDS,
                goals = s.goalInputs.filter { g -> g.isNotBlank() }.map { g -> Goal(g.trim()) },
                error = null,
            )
        }
        startCalibrationCountdown()
    }

    private fun startCalibrationCountdown() {
        clockJob?.cancel()
        clockJob = viewModelScope.launch {
            var left = CALIBRATION_SECONDS
            while (left > 0) {
                _state.update { it.copy(calibrationSecondsLeft = left) }
                delay(1000)
                left--
            }
            startSession()
        }
    }

    /** Sends config + start, turns on DND/blocking, starts the clock. */
    fun startSession() {
        val s = _state.value
        val config = SessionConfig(
            mode = s.mode,
            durationS = s.durationSeconds,
            goals = s.goals.map { it.text },
        )
        socket.sendConfig(config)
        socket.sendEvent(FocusEvent(FocusEvent.START))

        sessionStartElapsedMs = SystemClock.elapsedRealtime()
        sessionDurationS = s.durationSeconds
        sessionId = "fp-" + System.currentTimeMillis()
        prefs.sessionId = sessionId

        // F4: quiet the phone and arm the accessibility blocker.
        if (s.dndEnabled) dnd.enable()
        prefs.blockingSessionActive = true
        SessionService.start(getApplication())

        pickup.resetBaseline()
        pickup.armed = true
        musicRequestedAt = 0L

        _state.update {
            it.copy(
                screen = Screen.SESSION,
                sessionStarted = true,
                paused = null,
                musicPromptVisible = false,
                endedCancelled = false,
                serverReport = null,
                localElapsed = 0,
                localSecondsLeft = s.durationSeconds,
            )
        }
        startClock()
    }

    private var sessionId = ""

    private fun startClock() {
        clockJob?.cancel()
        clockJob = viewModelScope.launch {
            while (isActive) {
                val elapsed = ((SystemClock.elapsedRealtime() - sessionStartElapsedMs) / 1000).toInt()
                val left = (sessionDurationS - elapsed).coerceAtLeast(0)
                _state.update { it.copy(localElapsed = elapsed, localSecondsLeft = left) }
                if (left <= 0) {
                    endSession()
                    return@launch
                }
                delay(1000)
            }
        }
    }

    /** Stop button / timer expiry: tell the laptop, then show the report. */
    fun endSession() {
        if (_state.value.screen != Screen.SESSION) return
        socket.sendEvent(FocusEvent(FocusEvent.END))
        // Give the laptop a moment to push the final report, then land on REPORT.
        main.postDelayed({
            finishSession(cancelled = false)
        }, FINAL_REPORT_GRACE_MS)
        clockJob?.cancel()
    }

    /** Held-to-confirm cancel (10 s): sends `cancel`, tears everything down. */
    fun cancelSession() {
        if (_state.value.screen != Screen.SESSION) return
        socket.sendEvent(FocusEvent(FocusEvent.CANCEL))
        finishSession(cancelled = true)
    }

    private fun finishSession(cancelled: Boolean) {
        clockJob?.cancel()
        pickup.armed = false
        tone.stop()
        dnd.restore()
        prefs.blockingSessionActive = false
        SessionService.stop(getApplication())
        if (_state.value.paused?.kind == "call") {
            socket.sendEvent(FocusEvent(FocusEvent.CALL_END))
        }
        callListener.stop()
        _state.update {
            it.copy(
                screen = Screen.REPORT,
                sessionStarted = false,
                showSelfView = false,
                paused = null,
                musicPromptVisible = false,
                musicPlaying = false,
                endedCancelled = cancelled,
            )
        }
        refreshSystemGrants()
    }

    fun restartFlow() {
        clockJob?.cancel()
        _state.update {
            it.copy(
                screen = Screen.CONFIG,
                serverState = ServerState(),
                goals = emptyList(),
                thoughts = emptyList(),
                serverReport = null,
                localElapsed = 0,
                localSecondsLeft = 0,
                endedCancelled = false,
            )
        }
    }

    // ------------------------------------------------------------- live state

    private fun onServerState(next: ServerState) {
        _state.update { s ->
            val showPrompt = next.musicPrompt && !s.musicPromptVisible &&
                SystemClock.elapsedRealtime() - musicRequestedAt > 20_000
            s.copy(
                serverState = next,
                musicPromptVisible = showPrompt,
                localSecondsLeft = if (next.timeLeft > 0) next.timeLeft else s.localSecondsLeft,
            )
        }
    }

    fun toggleSelfView() = _state.update { it.copy(showSelfView = !it.showSelfView) }

    fun markGoal(index: Int) {
        val s = _state.value
        val goal = s.goals.getOrNull(index) ?: return
        if (goal.done) return
        val goals = s.goals.toMutableList()
        goals[index] = goal.copy(done = true)
        _state.update { it.copy(goals = goals) }
        socket.sendEvent(FocusEvent(FocusEvent.GOAL_DONE, JSONObject().put("goal", index)))
    }

    /** F13: one-tap thought parking. */
    fun parkThought(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        socket.sendEvent(FocusEvent(FocusEvent.THOUGHT, JSONObject().put("text", clean)))
        val at = _state.value.elapsedTotalSeconds
        _state.update { it.copy(thoughts = it.thoughts + ParkedThought(at, clean)) }
    }

    // ------------------------------------------------------------- break / call

    /** F9 break toggle. */
    fun toggleBreak() {
        val s = _state.value
        val paused = s.paused
        when {
            paused != null && paused.kind == "break" -> {
                socket.sendEvent(FocusEvent(FocusEvent.BREAK_END))
                _state.update { it.copy(paused = null) }
                setPickupArmed(true)
            }

            paused != null -> showToast("Finish the ${paused.kind} first")

            else -> {
                socket.sendEvent(FocusEvent(FocusEvent.BREAK))
                _state.update { it.copy(paused = PausedReason("break", "On a break")) }
                setPickupArmed(false)
            }
        }
    }

    private fun setPickupArmed(armed: Boolean) {
        pickup.armed = armed && _state.value.screen == Screen.SESSION
    }

    private fun onPickupDetected() {
        if (_state.value.screen != Screen.SESSION || _state.value.paused != null) return
        socket.sendEvent(FocusEvent(FocusEvent.PICKUP))
        post {
            _state.update { it.copy(pickedUpFlash = true) }
            main.postDelayed({ _state.update { it.copy(pickedUpFlash = false) } }, 1500)
        }
    }

    private fun onStarredCall(who: String) {
        post {
            if (_state.value.screen != Screen.SESSION || _state.value.paused != null) return@post
            socket.sendEvent(FocusEvent(FocusEvent.CALL))
            _state.update { it.copy(paused = PausedReason("call", "On a call with $who"), callActive = true) }
            setPickupArmed(false)
        }
    }

    private fun onStarredCallEnd() {
        post {
            if (!_state.value.callActive) return@post
            socket.sendEvent(FocusEvent(FocusEvent.CALL_END))
            _state.update { it.copy(paused = null, callActive = false) }
            setPickupArmed(true)
        }
    }

    /** Demo button: shows the paused UI and drives the break/call timers. */
    fun simulateStarredCall() {
        if (_state.value.screen != Screen.SESSION) return
        onStarredCall("Mum")
        main.postDelayed({ onStarredCallEnd() }, SIMULATED_CALL_MS)
    }

    // ------------------------------------------------------------------ music

    fun answerMusic(accept: Boolean) {
        socket.sendEvent(FocusEvent(FocusEvent.MUSIC_ANSWER, JSONObject().put("accept", accept)))
        musicRequestedAt = SystemClock.elapsedRealtime()
        if (accept) {
            tone.start()
            _state.update { it.copy(musicPromptVisible = false, musicPlaying = true) }
        } else {
            _state.update { it.copy(musicPromptVisible = false) }
        }
    }

    fun stopMusic() {
        tone.stop()
        _state.update { it.copy(musicPlaying = false) }
    }

    // ----------------------------------------------------------------- camera

    /** Receives JPEGs from the Activity's CameraStreamer (analysis thread). */
    fun onFrame(jpeg: ByteArray, width: Int, height: Int) {
        socket.sendFrame(jpeg)
    }

    // ------------------------------------------------------------------ misc

    fun showToast(message: String) {
        _state.update { it.copy(toast = message) }
        main.postDelayed({ _state.update { it.copy(toast = null) } }, 2500)
    }

    fun clearError() = _state.update { it.copy(error = null) }

    private fun startCallListener() {
        val contacts = prefs.starredContacts()
        callListener.setStarred(contacts)
        callListener.start()
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val ctx = getApplication<Application>()
        val expected = ctx.packageName + "/" + com.focusproof.app.blocking.AppBlockingService::class.java.name
        val enabled = Settings.Secure.getString(
            ctx.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    private fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    override fun onCleared() {
        clockJob?.cancel()
        reconnectJob?.cancel()
        pickup.stop()
        callListener.stop()
        tone.stop()
        socket.disconnect()
        dnd.restore()
        prefs.blockingSessionActive = false
        SessionService.stop(getApplication())
        super.onCleared()
    }

    companion object {
        const val CALIBRATION_SECONDS = 30
        private const val RECONNECT_MS = 2000L
        private const val MANUAL_RETRIES = 15
        private const val SIMULATED_CALL_MS = 10_000L
        private const val FINAL_REPORT_GRACE_MS = 800L

        /** Accepts "192.168.1.2:8000", "http://...", full ws URLs; returns a ws:// URL. */
        fun normaliseUrl(raw: String): String {
            val t = raw.trim()
            if (t.isEmpty()) return ""
            return when {
                t.startsWith("ws://") || t.startsWith("wss://") -> t
                t.startsWith("http://") -> "ws://" + t.removePrefix("http://")
                t.startsWith("https://") -> "wss://" + t.removePrefix("https://")
                t.contains("://") -> t
                else -> "ws://$t"
            }
        }

        /** Pulls a ws URL out of QR content (plain URL or "focusproof?ws=..."). */
        fun extractWsUrl(text: String): String? {
            val wsRegex = Regex("""wss?://[^\s"'<>]+""")
            wsRegex.find(text)?.let { return it.value }
            val httpRegex = Regex("""https?://[^\s"'<>]+""")
            httpRegex.find(text)?.let { return normaliseUrl(it.value) }
            if (text.contains("/ws") && text.contains(":")) return normaliseUrl(text)
            return null
        }

        /** URL host shown in the error log. */
        fun hostOf(url: String): String = url.substringAfter("://").substringBefore("/")
    }
}
