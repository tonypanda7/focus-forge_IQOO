"""Regression: a slow or failing model must never cause a false red or a beep.

The 7B model takes ~11-14 s per judgement. When it times out the judge returns
ok=False; the old rules must not then declare "distracted" and start beeping.
"""

from __future__ import annotations

import numpy as np
import pytest
from fastapi.testclient import TestClient

from focusproof import server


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


def _fast_model_stub(session):
    """A judge that is 'available' but always returns a failed verdict."""
    from focusproof.intent import IntentCombiner
    from focusproof.llm_judge import LlmJudge, Verdict

    judge = LlmJudge(interval_s=0.0)
    judge.available = True
    judge.judge = lambda: Verdict(ok=False, raw="error: timed out")  # type: ignore[method-assign]
    session.judge = judge
    session.intent = IntentCombiner()


def test_judge_failure_does_not_turn_orb_red(client):
    s = server._state["session"]
    _fast_model_stub(s)
    s.last_verdict = {"ok": False, "raw": "error: timed out"}

    with client.websocket_connect("/ws") as ws:
        ws.receive_json()
        for _ in range(40):  # ~8 s of frameless-looking frames
            ws.send_bytes(jpeg_frame())

    st = client.get("/api/state").json()
    assert st["state"] != "distracted", "a timed-out judge must not go red"
    assert st.get("nudge") is not True, "a timed-out judge must not beep"


def test_nudge_guard_with_failed_judge():
    """Mirror of the guard in _handle_frame."""
    def nudge_kind(state_value, judge_ok, judge_failed, judge_verdict, window_kind):
        if judge_failed:
            return None
        if judge_ok and judge_verdict in ("studying", "thinking") and state_value != "distracted":
            return None
        kind = window_kind
        if state_value == "distracted":
            kind = kind or "distracted"
        return kind

    # Even with a blank-stare window, a failed judge stays silent.
    assert nudge_kind("distracted", False, True, "", "blank") is None
    # A real distracted verdict still beeps.
    assert nudge_kind("distracted", True, False, "distracted", "blank") == "blank"


def test_no_verdict_yet_is_not_distracted(client):
    """Regression: before the first judgement the old rules must not go red.

    A brief shake early in a session used to show 'distracted' because no
    verdict existed yet and the threshold rules spoke first.
    """
    s = server._state["session"]
    from focusproof.intent import IntentCombiner
    from focusproof.llm_judge import LlmJudge

    s.judge = LlmJudge()
    s.intent = IntentCombiner()
    s.last_verdict = {}  # judge attached, has not spoken yet
    s.engine.state = server.State.DISTRACTED  # rules would say red

    st = client.get("/api/state").json()
    assert st["state"] != "distracted"
    assert st.get("nudge") is not True
