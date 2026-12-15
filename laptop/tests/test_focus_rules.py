"""Unit tests for the focus rules engine (no MediaPipe / camera needed)."""

from __future__ import annotations

import pytest

from focusproof.focus_rules import (
    FocusEngine,
    Label,
    Observation,
    State,
    WorkMode,
    eye_aspect_ratio,
    head_angles,
)
from focusproof.session import new_session

FOCUSED = Observation(face=True, yaw=0, pitch=0, ear=0.3, eye_offset=0.0)
NO_FACE = Observation(face=False)
CLOSED = Observation(face=True, ear=0.1)
TURNED = Observation(face=True, yaw=45.0, ear=0.3)


def feed(engine: FocusEngine, obs: Observation, start: float, duration: float, step: float = 0.1) -> list:
    snaps = []
    t = start
    while t <= start + duration + 1e-9:
        snaps.append(engine.tick(t, obs))
        t += step
    return snaps


def test_no_face_fires_after_5s():
    e = FocusEngine()
    e.start(0.0)
    feed(e, FOCUSED, 0.0, 1.0)
    snaps = feed(e, NO_FACE, 1.1, 4.0)
    assert snaps[-1].state is State.FOCUSED  # not yet fired (< 5 s)
    snaps = feed(e, NO_FACE, 5.2, 2.0)
    assert snaps[-1].label is Label.NO_FACE
    assert snaps[-1].reason == "Away from desk"
    assert snaps[-1].state is State.DRIFTING  # fired but not sustained yet
    snaps = feed(e, NO_FACE, 7.3, 5.0)  # sustain past DISTRACTED_AFTER_S
    assert snaps[-1].state is State.DISTRACTED  # sustained -> red


def test_head_turned_needs_5s():
    e = FocusEngine()
    e.start(0.0)
    snaps = feed(e, TURNED, 0.0, 4.9)
    assert all(s.state is State.FOCUSED for s in snaps)
    snaps = feed(e, TURNED, 5.0, 3.0)
    assert snaps[-1].reason == "Looking away"
    assert snaps[-1].state is not State.FOCUSED


def test_blinking_never_fires_eyes_closed():
    e = FocusEngine()
    e.start(0.0)
    # Simulate blinking: closed for 0.2 s, open for 0.8 s, repeatedly.
    t = 0.0
    snaps = []
    for _ in range(10):
        for _ in range(2):  # ~0.2 s closed
            snaps.append(e.tick(t, CLOSED)); t += 0.1
        for _ in range(8):  # ~0.8 s open
            snaps.append(e.tick(t, FOCUSED)); t += 0.1
    # The per-frame label may read EYES_CLOSED during the blink; what matters is
    # that the session never leaves the focused state and never says "Drowsy".
    assert all(s.state is State.FOCUSED for s in snaps)
    assert all(s.reason != "Drowsy" for s in snaps)


def test_eyes_closed_long_fires_after_30s():
    e = FocusEngine()
    e.start(0.0)
    snaps = feed(e, CLOSED, 0.0, 29.0, step=0.5)
    assert snaps[-1].state is State.FOCUSED  # not yet 30 s
    snaps = feed(e, CLOSED, 29.5, 2.0, step=0.5)
    assert snaps[-1].reason == "Drowsy"


def test_eyes_off_depends_on_work_mode():
    # eye_offset is normalised (0 = neutral, 1 = at the eye corner), and the
    # mode threshold is eyes_off_deg / 90. A 0.26 offset is away for Screen
    # (20 deg -> 0.22) but inside the wider Book cone (28 deg -> 0.31).
    offset = Observation(face=True, eye_offset=0.26)

    strict = FocusEngine()
    strict.start(0.0)
    strict.set_mode(WorkMode.screen())
    feed(strict, offset, 0.0, 6.0)
    assert strict.state is not State.FOCUSED

    lenient = FocusEngine()
    lenient.start(0.0)
    lenient.set_mode(WorkMode.book())
    feed(lenient, offset, 0.0, 6.0)
    assert lenient.state is State.FOCUSED


def test_return_to_blue_after_2s():
    e = FocusEngine()
    e.start(0.0)
    feed(e, NO_FACE, 0.0, 7.0)
    assert e.state is not State.FOCUSED
    snaps = feed(e, FOCUSED, 7.1, 1.5)
    assert snaps[-1].state is not State.FOCUSED  # < 2 s normal
    snaps = feed(e, FOCUSED, 8.7, 1.0)
    assert snaps[-1].state is State.FOCUSED
    assert snaps[-1].reason == ""

def test_pickup_is_immediate():
    e = FocusEngine()
    e.start(0.0)
    snap = e.tick(0.1, Observation(picked_up=True))
    assert snap.label is Label.PICKED_UP
    assert snap.state is State.DISTRACTED
    assert snap.reason == "Phone picked up"


def test_focus_percent_excludes_pause():
    e = FocusEngine()
    e.start(0.0)
    feed(e, FOCUSED, 0.0, 10.0)  # 10 s focused, clock now at 10.0
    e.pause(10.0, "Call")  # pause() consumes the 0->10 s span
    e.resume(30.0)  # 20 s paused, not counted
    feed(e, FOCUSED, 30.0, 10.0)  # 10 s focused again
    e.finalize(40.0)
    # 40 s of wall-clock, 20 s of it paused, so ~20 s counted and all focused.
    assert e.counted_seconds == pytest.approx(20.0, abs=0.5)
    assert e.focus_percent == pytest.approx(100.0, abs=1.0)


def test_engine_backed_session_report_shape():
    s = new_session(now=0.0)
    s.engine.tick(0.0, FOCUSED)
    s.engine.tick(1.0, FOCUSED)
    s.timeline.append({"t": 1.0, "state": "focused", "label": "focused", "reason": ""})
    s.goals_done[0] = True
    rep = s.report()
    for key in ("focus_percent", "duration_s", "goals_done", "timeline", "goals_total"):
        assert key in rep
    assert rep["goals_done"] == 1
    assert rep["breakdown"]["focused"] == 100.0


def test_geometry_helpers_run():
    lm = [(0.5, 0.5, 0.0)] * 478
    lm[1] = (0.5, 0.5, 0.0)
    lm[234] = (0.3, 0.5, 0.0)
    lm[454] = (0.7, 0.5, 0.0)
    lm[10] = (0.5, 0.2, 0.0)
    lm[152] = (0.5, 0.8, 0.0)
    lm[33] = (0.4, 0.4, 0.0)
    lm[263] = (0.6, 0.4, 0.0)
    yaw, pitch, roll = head_angles(lm)
    assert yaw == pytest.approx(0.0, abs=5.0)
    assert isinstance(eye_aspect_ratio(lm), float)
