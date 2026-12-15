"""Regression: the phone orb must follow the LLM judge, not the old rules.

The APK reads the top-level `state` from /api/state and the WebSocket payload.
A bug here turns the orb red while the person is thinking/studying.
"""

from __future__ import annotations

import numpy as np
import pytest
from fastapi.testclient import TestClient

from focusproof import server
from focusproof.intent import OrbState


@pytest.fixture()
def client():
    server._state["analyzer"] = None
    server._state["session"] = server.start_session()
    with TestClient(server.app) as c:
        yield c


def jpeg_frame() -> bytes:
    import cv2

    ok, buf = cv2.imencode(".jpg", np.zeros((360, 480, 3), np.uint8))
    assert ok
    return buf.tobytes()


def _enable_fake_judge(session):
    from focusproof.intent import IntentCombiner
    from focusproof.llm_judge import LlmJudge

    judge = LlmJudge()
    judge.available = True
    session.judge = judge
    session.intent = IntentCombiner()


def test_api_state_reports_judge_thinking_as_focused(client):
    s = server._state["session"]
    _enable_fake_judge(s)
    # Simulate a completed, valid judgement of "thinking".
    s.last_verdict = {
        "ok": True,
        "verdict": "thinking",
        "confidence": 0.8,
        "why": "looking away to think",
        "state": "focused",
    }
    s.intent.on_verdict("thinking", 0.8, "looking away to think")

    st = client.get("/api/state").json()
    assert st["state"] == OrbState.FOCUSED.value, st["state"]
    assert st["reason"] == "looking away to think"


def test_api_state_reports_judge_distracted(client):
    s = server._state["session"]
    _enable_fake_judge(s)
    s.intent.on_verdict("distracted", 0.9, "talking", strong_cue=True)
    s.last_verdict = {"ok": True, "verdict": "distracted", "confidence": 0.9, "why": "talking"}

    st = client.get("/api/state").json()
    assert st["state"] == OrbState.DISTRACTED.value


def test_focus_percent_follows_timeline(client):
    s = server._state["session"]
    s.timeline = [
        {"t": 0, "state": "focused", "label": "focused", "reason": ""},
        {"t": 1, "state": "focused", "label": "focused", "reason": ""},
        {"t": 2, "state": "distracted", "label": "x", "reason": "talking"},
        {"t": 3, "state": "focused", "label": "focused", "reason": ""},
    ]
    assert s.focus_percent_from_timeline() == pytest.approx(75.0)
    assert client.get("/api/report").json()["focus_percent"] == pytest.approx(75.0)
