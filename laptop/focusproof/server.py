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

HERE = Path(__file__).resolve().parent
STATIC = HERE / "static"

app = FastAPI(title="FocusProof")
app.mount("/static", StaticFiles(directory=STATIC), name="static")

_state = {"session": start_session(), "analyzer": None, "loop": None}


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


@app.get("/api/state")
async def api_state() -> dict:
    s = _state["session"]
    now = time.monotonic()
    v = s.view
    reconnecting = bool(v.frame_id) and (now - v.recv_t) > 2.0
    if reconnecting and s.connected:
        # PRD: "If the link drops, show Reconnecting and do not count that time."
        s.engine.mark_link_down(s.elapsed(now))
    return {
        "connected": s.connected,
        "reconnecting": reconnecting,
        "state": s.engine.state.value,
        "reason": s.engine.reason,
        "label": _last_label(s),
        "focus_percent": round(s.engine.focus_percent, 1),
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
        "model_ready": _state["analyzer"] is not None or (HERE.parent / "models" / "face_landmarker.task").exists(),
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
    elif kind == "pickup":
        # Immediate, no debounce (PRD section 5).
        snap = s.engine.tick(s.elapsed(), Observation(picked_up=True))
        s.log(t, "pickup", "Phone picked up")
        await ws.send_text(json.dumps(_state_payload(s, snap)))
    elif kind == "call":
        s.engine.pause(t, "Call from starred contact")
        s.log(t, "call", "Call from starred contact, session paused")
    elif kind == "call_end":
        s.engine.resume(t)
        s.log(t, "call", "Call ended, session resumed")
    elif kind == "break":
        s.engine.pause(t, "On a break")
        s.log(t, "break", "Break started")
    elif kind == "break_end":
        s.engine.resume(t)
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

    s.timeline.append({"t": round(t, 1), "state": snap.state.value, "label": snap.label.value, "reason": snap.reason})
    s.timeline[:] = s.timeline[-1500:]
    for ev in snap.events:
        s.log(t, "focus", ev)


def _state_payload(s, snap=None) -> dict:
    return {
        "type": "state",
        "state": (snap.state if snap else s.engine.state).value,
        "reason": snap.reason if snap else s.engine.reason,
        "focus_percent": round(s.engine.focus_percent, 1),
        "eye_points": s.view.eye_points,
        "face_points": s.view.face_points,
        "label": snap.label.value if snap else "focused",
        "elapsed": round(s.elapsed(), 1),
        "time_left": s.time_left(),
        "music_prompt": s.music_offered,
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
