"""FocusProof laptop server.

One process, one command:
    uv run uvicorn focusproof.server:app --host 0.0.0.0 --port 8000

Endpoints
  GET  /            dashboard (laptop)
  GET  /phone       phone mirror / simulator
  GET  /qr.png      QR code encoding the ws URL for the phone
  GET  /api/state   JSON snapshot (dashboard polling)
  GET  /api/report  JSON report
  GET  /api/meta    connection info (ip, ws url, model ready)
  WS   /ws          phone <-> laptop protocol (PRD section 2)
"""

from __future__ import annotations

import asyncio
import io
import json
import os
import socket
import time
from pathlib import Path

from fastapi import FastAPI, WebSocket, WebSocketDisconnect
from fastapi.responses import HTMLResponse, JSONResponse, Response, StreamingResponse
from fastapi.staticfiles import StaticFiles

from .focus_rules import Observation, State, WorkMode
from .session import SessionConfig, Thought, new_session, start_session
from .vision import FaceAnalyzer
from .drift import suggest_break
from .intent import IntentCombiner, OrbState
from .llm_judge import DEFAULT_MODEL, LlmJudge
from .instant import InstantOverrides

HERE = Path(__file__).resolve().parent
STATIC = HERE / "static"

app = FastAPI(title="FocusProof")
app.mount("/static", StaticFiles(directory=STATIC), name="static")

_state = {"session": start_session(), "analyzer": None, "loop": None}

# The LLM judge is on by default; set FOCUSPROOF_LLM=0 to fall back to the
# original threshold rules (useful if the model is slow on demo day).
LLM_ENABLED = os.environ.get("FOCUSPROOF_LLM", "1") != "0"
LLM_MODEL = os.environ.get("FOCUSPROOF_LLM_MODEL", DEFAULT_MODEL)
LLM_INTERVAL_S = float(os.environ.get("FOCUSPROOF_LLM_INTERVAL", "6"))


def _attach_judge(session) -> None:
    # The fast-path overrides run even without an LLM: a second person or a
    # picked-up phone is a fact, not a judgement.
    session.instant = InstantOverrides()
    if not LLM_ENABLED:
        session.judge = None
        session.intent = None
        return
    judge = LlmJudge(model=LLM_MODEL, interval_s=LLM_INTERVAL_S)
    session.judge = judge
    session.intent = IntentCombiner()
    print(f"[focusproof] LLM judge: {LLM_MODEL} every {LLM_INTERVAL_S:.0f}s "
          f"({'ready' if judge.available else 'model not found; rules fallback'})", flush=True)
    # Warm the model in the background so the first verdict is not delayed by a
    # 10 s cold start. Runs on the shared worker, never blocks frames.
    if judge.available:
        import asyncio

        def warm() -> None:
            try:
                judge.warm()
            except Exception:
                pass

        try:
            asyncio.get_running_loop().run_in_executor(_executor(), warm)
        except RuntimeError:
            pass


def _analyzer() -> FaceAnalyzer | None:
    if _state["analyzer"] is None:
        try:
            _state["analyzer"] = FaceAnalyzer()
        except Exception as exc:  # model not downloaded or mediapipe missing
            print(f"[focusproof] vision unavailable: {exc}")
            return None
    return _state["analyzer"]


def lan_ip() -> str:
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("8.8.8.8", 80))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


PORT = int(os.environ.get("PORT", "8000"))


def ws_url() -> str:
    return f"ws://{lan_ip()}:{PORT}/ws"


@app.get("/", response_class=HTMLResponse)
async def dashboard() -> str:
    return (STATIC / "dashboard.html").read_text()


@app.get("/phone", response_class=HTMLResponse)
async def phone_mirror() -> str:
    return (STATIC / "phone.html").read_text()


@app.get("/report", response_class=HTMLResponse)
async def report_page() -> str:
    return (STATIC / "report.html").read_text()


@app.get("/qr.png")
async def qr_png() -> Response:
    import qrcode

    img = qrcode.make(ws_url())
    buf = io.BytesIO()
    img.save(buf, format="PNG")
    return Response(buf.getvalue(), media_type="image/png")


@app.get("/api/meta")
async def meta() -> dict:
    return {
        "ip": lan_ip(),
        "ws_url": ws_url(),
        "model_ready": (HERE.parent / "models" / "face_landmarker.task").exists(),
        "modes": [
            {"key": m.key, "name": m.name, "eyes_off_deg": m.eyes_off_deg}
            for m in (WorkMode.screen(), WorkMode.book(), WorkMode.writing())
        ],
    }


def _now_elapsed(s) -> float:
    """Session-relative seconds, matching the timestamps fed to the overrides."""
    return s.elapsed()


def _decide_state(s, snap=None) -> tuple[str, str, str]:
    """Single source of truth for (state, reason, label).

    The LLM judge owns the orb once it has a good verdict. If the judge is
    enabled but its last call failed (slow model, garbled reply), we stay
    conservative: never turn red on the old rules alone, because that is what
    made a timeout look like distraction.
    """
    instant_reason = s.instant.active(_now_elapsed(s)) if s.instant is not None else None
    if instant_reason:
        # Unambiguous facts bypass the model entirely and show at once.
        label = "focused" if snap is None else snap.label.value
        return "distracted", instant_reason, label

    judge_ok = bool(s.intent is not None and s.last_verdict.get("ok"))
    judge_failed = bool(s.intent is not None and s.last_verdict and not s.last_verdict.get("ok"))
    # Judge attached but has not spoken yet (the first window is still filling).
    judge_pending = s.intent is not None and not s.last_verdict

    if judge_ok:
        state_value = s.intent.state.value
        reason = s.intent.reason or s.intent.why
    else:
        state_value = (snap.state.value if snap else s.engine.state.value)
        reason = (snap.reason if snap else s.engine.reason)
        # Until the judge has an opinion (or if its last call failed), the old
        # threshold rules must not declare distraction on their own: that is
        # what made a brief shake look like a long distraction.
        if (judge_failed or judge_pending) and state_value == "distracted":
            state_value = "focused"
            reason = ""

    if snap is None:
        label = "focused"
    elif judge_ok:
        label = "focused" if state_value == "focused" else ("drifting" if state_value == "drifting" else snap.label.value)
    else:
        label = snap.label.value
    return state_value, reason, label


@app.get("/api/state")
async def api_state() -> dict:
    s = _state["session"]
    now = time.monotonic()
    v = s.view
    reconnecting = bool(v.frame_id) and (now - v.recv_t) > 2.0
    if reconnecting and s.connected:
        # PRD: "If the link drops, show Reconnecting and do not count that time."
        s.engine.mark_link_down(s.elapsed(now))
    state_value, reason, _label = _decide_state(s)
    return {
        "connected": s.connected,
        "reconnecting": reconnecting,
        "state": state_value,
        "reason": reason,
        "label": _last_label(s),
        "focus_percent": s.focus_percent_from_timeline(),
        "elapsed": round(s.elapsed(), 1),
        "time_left": s.time_left(),
        "fps": s.fps(),
        "latency_ms": round(s.latency_ms, 1),
        "head_angle": [round(a, 1) for a in v.head_angle],
        "eye_state": v.eye_state,
        "eye_points": v.eye_points,
        "face_points": v.face_points,
        "frame_size": [v.width, v.height],
        "frame_id": v.frame_id,
        "events": s.events[-40:],
        "timeline": s.timeline[-600:],
        "goals": list(zip(s.cfg.goals, s.goals_done)),
        "thoughts": [{"t": th.t, "text": th.text} for th in s.thoughts],
        "mode": s.cfg.mode.key,
        "music_prompt": s.music_offered,
        "nudge": s.nudge,
        "nudge_kind": s.nudge_kind,
        "model_ready": _state["analyzer"] is not None or (HERE.parent / "models" / "face_landmarker.task").exists(),
        "judge": s.last_verdict,
        "llm_model": LLM_MODEL if s.judge is not None else None,
        "llm_interval_s": LLM_INTERVAL_S if s.judge is not None else None,
        "llm_ready": bool(s.judge is not None and getattr(s.judge, "available", False)),
    }


@app.get("/api/report")
async def api_report() -> dict:
    return _state["session"].report()


@app.get("/api/drift")
async def api_drift() -> dict:
    """F14: drift pattern from labelled sample history."""
    s = _state["session"]
    return suggest_break(s.elapsed() / 60.0)


@app.post("/api/drift/clock")
async def api_drift_clock(minutes: float = 27.0) -> dict:
    """Demo helper: pretend the session has been running for N minutes."""
    s = _state["session"]
    s.t0 = time.monotonic() - minutes * 60.0
    return suggest_break(minutes)


def _last_label(s) -> str:
    for row in reversed(s.timeline):
        return row.get("label", "focused")
    return "focused"


@app.get("/frame")
async def frame() -> Response:
    return Response(_state["session"].view.jpeg, media_type="image/jpeg")


@app.websocket("/ws")
async def ws_phone(ws: WebSocket) -> None:
    await ws.accept()
    s = _state["session"]
    s.connected = True
    s.log(s.elapsed(), "link", "Phone connected")
    analyzer = _analyzer()
    calib_samples = []
    sender = asyncio.create_task(_push_states(ws))

    def send_state_now() -> dict:
        return _state_payload(s)

    try:
        await ws.send_text(json.dumps({"type": "hello", "ws_url": ws_url()}))
        while True:
            msg = await ws.receive()
            if msg.get("type") == "websocket.disconnect":
                break
            if msg.get("text"):
                await _handle_text(ws, s, json.loads(msg["text"]))
                continue
            if msg.get("bytes") is None:
                continue
            await _handle_frame(s, analyzer, msg["bytes"], calib_samples)
    except WebSocketDisconnect:
        pass
    finally:
        sender.cancel()
        s.connected = False
        s.engine.mark_link_down(s.elapsed())
        s.log(s.elapsed(), "link", "Phone disconnected")


async def _handle_text(ws: WebSocket, s, payload: dict) -> None:
    kind = payload.get("event") or payload.get("type")
    t = s.elapsed()
    if kind == "config":
        cfg = payload.get("config", payload)
        mode = WorkMode.from_key(cfg.get("mode", s.cfg.mode.key))
        s.cfg.mode = mode
        s.engine.set_mode(mode)
        if "duration_s" in cfg:
            s.cfg.duration_s = int(cfg["duration_s"])
        if "goals" in cfg:
            s.cfg.goals = list(cfg["goals"])
            s.goals_done = [False] * len(s.cfg.goals)
        s.log(t, "config", f"Session configured: {mode.name}, {s.cfg.duration_s // 60} min")
    elif kind == "start":
        s.t0 = time.monotonic()
        s.engine.start(0.0)
        s.log(t, "session", "Session started")
        if s.judge is None and LLM_ENABLED:
            _attach_judge(s)
        if s.judge is not None:
            s.judge.set_mode(s.cfg.mode.key)
            s.log(t, "judge", f"LLM judging every {LLM_INTERVAL_S:.0f}s ({LLM_MODEL})")
    elif kind == "pickup":
        # A brief knock is tolerated; only sustained shaking counts as
        # distraction (handled in InstantOverrides.pickup_grace_s).
        snap = s.engine.tick(s.elapsed(), Observation(picked_up=True))
        if s.instant is not None:
            s.instant.on_pickup(t)
        s.last_pickup_at = t
        s.log(t, "pickup", "Phone movement")
        await ws.send_text(json.dumps(_state_payload(s, snap)))
    elif kind == "call":
        s.engine.pause(t, "Call from starred contact")
        if s.intent is not None:
            s.intent.pause("Call from starred contact")
        s.log(t, "call", "Call from starred contact, session paused")
    elif kind == "call_end":
        s.engine.resume(t)
        if s.intent is not None:
            s.intent.resume()
        s.log(t, "call", "Call ended, session resumed")
    elif kind == "break":
        s.engine.pause(t, "On a break")
        if s.intent is not None:
            s.intent.pause("On a break")
        s.log(t, "break", "Break started")
    elif kind == "break_end":
        s.engine.resume(t)
        if s.intent is not None:
            s.intent.resume()
        s.log(t, "break", "Break over")
    elif kind == "goal_done":
        idx = int(payload.get("goal", 0))
        if 0 <= idx < len(s.goals_done):
            s.goals_done[idx] = True
        s.log(t, "goal", f"Goal done: {s.cfg.goals[idx] if idx < len(s.cfg.goals) else idx}")
    elif kind == "thought":
        s.thoughts.append(Thought(t=round(t, 1), text=str(payload.get("text", ""))[:280]))
        s.log(t, "thought", "Thought parked")
    elif kind == "music_answer":
        s.music_offered = False
        s.log(t, "music", "Music accepted" if payload.get("accept") else "Music declined")
    elif kind == "cancel":
        s.cancelled = True
        s.log(t, "session", "Session cancelled (held 10 s)")
        await ws.send_text(json.dumps({"type": "report", **s.report()}))
    elif kind == "end":
        s.engine.finalize(t)
        s.log(t, "session", "Session ended")
        await ws.send_text(json.dumps({"type": "report", **s.report()}))
    elif kind == "frame_time":
        # Capture timestamp in epoch ms, sent just before its JPEG frame.
        s.pending_capture_ms = float(payload.get("ms", 0)) or None


async def _handle_frame(s, analyzer, jpeg: bytes, calib_samples: list) -> None:
    now = time.monotonic()
    t = s.elapsed(now)
    s.last_frame_at = now
    s.fps_window.append(now)
    s.fps_window[:] = [x for x in s.fps_window if now - x <= 2.0]

    if analyzer is None:
        analyzer = _analyzer()
    if analyzer is None:
        return

    start = time.perf_counter()
    ts_ms = int(t * 1000)
    res = analyzer.analyze(jpeg, ts_ms)
    s.view.process_ms = (time.perf_counter() - start) * 1000

    snap = s.engine.tick(t, res.obs)
    s.focus_streak = snap.focus_streak
    if snap.focus_streak >= 3 and not s.music_offered and s.engine.state is State.DISTRACTED:
        s.music_offered = True
        s.log(t, "music", "Repeated distraction: offered calming music")

    # --- LLM judge: gather signals every frame, decide every interval -------
    if s.judge is not None:
        work_mode = s.cfg.mode
        gaze_on_work = (
            res.obs.face
            and res.obs.ear >= 0.19
            and res.obs.eye_offset <= work_mode.eyes_off_deg / 90.0
            and abs(res.obs.yaw - s.engine.calibration.yaw) <= 35
        )
        head_turned = abs(res.obs.yaw - s.engine.calibration.yaw) > 35
        s.judge.set_mode(work_mode.key)
        s.judge.feed(res.obs, t, gaze_on_work, head_turned)
        if s.judge.due() and not s.judge_busy and not s.engine.paused:
            _kick_judge(s, t, res)

    # Fast path: a second person in frame is acted on every frame, in ~1 s,
    # without waiting for the next LLM judgement.
    if s.instant is not None and not s.engine.paused:
        # Deterministic rule: eyes closed for 10 s is sleeping, no model needed.
        s.instant.observe_eyes(t, bool(res.obs.face), bool(res.obs.face and res.obs.ear < 0.19))
        # Head shaking / hand waving / dancing: sustained motion for 5 s reads
        # as "High motion" without waiting for the next model window.
        s.instant.observe_motion(
            t,
            float(getattr(res.obs, "head_motion", 0.0) or 0.0),
            float(getattr(res.obs, "hand_movement", 0.0) or 0.0),
        )
        # The phone reports movement only while moving; if none has arrived for
        # a moment it is still, so the shake grace timer restarts.
        if s.last_pickup_at >= 0 and (t - s.last_pickup_at) > 1.5:
            s.instant.clear_pickup(t)

    # One shared decision function keeps the orb identical for the phone,
    # the dashboard and the timeline.
    state_value, reason, label = _decide_state(s, snap)

    # Gentle beep nudge: only once genuinely off-task, never for thinking.
    # The judge's verdict wins: no beep while it says studying/thinking, since
    # briefly leaving the desk or pausing to think is normal focus behaviour.
    old_nudge = s.nudge
    judge_ok = bool(s.last_verdict.get("ok"))
    judge_failed = bool(s.last_verdict) and not judge_ok
    judge_pending = s.judge is not None and not s.last_verdict
    judge_verdict = s.last_verdict.get("verdict", "")
    if judge_failed or judge_pending:
        # A model error is not evidence of distraction: stay quiet and let the
        # next judgement decide, rather than beeping on the rules fallback.
        nudge_kind = None
    elif judge_ok and judge_verdict in ("studying", "thinking") and state_value != "distracted":
        nudge_kind = None
    else:
        nudge_kind = s.judge.window().nudge() if s.judge is not None else None
        if state_value == "distracted":
            nudge_kind = nudge_kind or "distracted"
    if nudge_kind:
        s.nudge = True
        s.nudge_kind = nudge_kind
        if not old_nudge:
            s.log(t, "nudge", f"Gentle nudge ({nudge_kind})")
    else:
        s.nudge = False
        s.nudge_kind = ""

    s.view.jpeg = jpeg
    s.view.width, s.view.height = res.width, res.height
    s.view.eye_points = res.eye_points
    s.view.face_points = res.face_points
    s.view.frame_id += 1
    s.view.recv_t = now
    s.view.head_angle = (res.obs.yaw, res.obs.pitch, res.obs.roll)
    s.view.eye_state = "closed" if res.obs.ear < 0.19 else "open"
    # Real capture-to-dashboard delay if the phone told us when it captured,
    # otherwise the server-side processing time.
    if s.pending_capture_ms is not None:
        s.latency_ms = max(0.0, time.time() * 1000.0 - s.pending_capture_ms)
        s.pending_capture_ms = None
    else:
        s.latency_ms = s.view.process_ms

    s.timeline.append({"t": round(t, 1), "state": state_value, "label": label, "reason": reason})
    s.timeline[:] = s.timeline[-1500:]
    for ev in snap.events:
        s.log(t, "focus", ev)


def _kick_judge(s, t: float, res) -> None:
    """Run one LLM judgement in a worker thread (never blocks the frame loop)."""
    import asyncio

    s.judge_busy = True

    def work() -> None:
        started = time.monotonic()
        try:
            verdict = s.judge.judge()
        except Exception as exc:  # never let the judge kill the session
            verdict = None
            logger_print(f"judge error: {exc}")
        took = time.monotonic() - started
        try:
            if verdict is not None and verdict.ok:
                why = (verdict.why or "").lower()
                # The AI decides; its own words say whether this is a social
                # cue, which escalates faster than a vague drift.
                strong_cue = "another person" in why or "talking" in why
                s.intent.on_verdict(verdict.verdict, verdict.confidence, verdict.why, strong_cue)
                s.last_verdict = {
                    "ok": True,
                    "verdict": verdict.verdict,
                    "confidence": verdict.confidence,
                    "why": verdict.why,
                    "state": s.intent.state.value,
                }
                s.log(t, "judge", f"{verdict.verdict} ({verdict.confidence:.2f}) {verdict.why} [{took:.1f}s]")
            elif verdict is not None:
                # Model gave prose or failed: keep rules as the source of truth.
                s.last_verdict = {"ok": False, "raw": verdict.raw}
        finally:
            s.judge_busy = False

    asyncio.get_running_loop().run_in_executor(_executor(), work)
def _executor():
    pool = _state.get("executor")
    if pool is None:
        from concurrent.futures import ThreadPoolExecutor

        pool = ThreadPoolExecutor(max_workers=1, thread_name_prefix="llm-judge")
        _state["executor"] = pool
    return pool


def logger_print(msg: str) -> None:
    print(f"[focusproof] {msg}", flush=True)


def _state_payload(s, snap=None) -> dict:
    state_value, reason, _label = _decide_state(s, snap)
    return {
        "type": "state",
        "state": state_value,
        "reason": reason,
        "judge": s.last_verdict,
        "focus_percent": s.focus_percent_from_timeline(),
        "eye_points": s.view.eye_points,
        "face_points": s.view.face_points,
        "label": snap.label.value if snap else "focused",
        "elapsed": round(s.elapsed(), 1),
        "time_left": s.time_left(),
        "music_prompt": s.music_offered,
        "nudge": s.nudge,
        "nudge_kind": s.nudge_kind,
        "focus_streak": s.focus_streak,
    }


async def _push_states(ws: WebSocket) -> None:
    """Push state to the phone ~4x/sec so the orb reacts even between frames."""
    s = _state["session"]
    try:
        while True:
            await ws.send_text(json.dumps(_state_payload(s)))
            await asyncio.sleep(0.25)
    except Exception:
        return
