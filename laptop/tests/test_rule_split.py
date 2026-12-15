"""The final architecture split:

  deterministic: eyes closed 10 s, head/hand motion 5 s, phone shake 4 s
  AI-decided:    talking, second person
"""

from __future__ import annotations

from focusproof.instant import InstantOverrides
from focusproof.llm_judge import Window


def w(**kw) -> Window:
    base = dict(frames=30, seconds=6, face_pct=95, gaze_on_work_pct=50)
    base.update(kw)
    return Window(**base)


# ------------------------------------------------------------ AI-decided rules


def test_second_person_is_ai_decided():
    assert w(max_faces=2).hint().startswith("distracted")


def test_talking_without_work_evidence_is_distracted():
    h = w(mouth_changes=12, mouth_active_pct=55, gaze_on_work_pct=5).hint()
    assert h.startswith("distracted")


def test_self_talk_while_working_stays_thinking():
    h = w(mouth_changes=10, mouth_active_pct=45, gaze_on_work_pct=55, hand_near_face_pct=30).hint()
    assert h.startswith("thinking")


# -------------------------------------------------------- deterministic rules


def _fire(fn, seconds: float, step: float = 0.2):
    o = InstantOverrides()
    t, fired = 0.0, None
    while t < seconds + 8:
        fn(o, t, t < seconds)
        if o.active(t) and fired is None:
            fired = round(t, 1)
        t += step
    return fired


def test_motion_rule_needs_5s():
    assert _fire(lambda o, t, on: o.observe_motion(t, 0.95 if on else 0, 0.95 if on else 0), 3) is None
    fired = _fire(lambda o, t, on: o.observe_motion(t, 0.95 if on else 0, 0.95 if on else 0), 7)
    assert fired is not None and 4.8 <= fired <= 5.6


def test_eyes_rule_needs_10s():
    assert _fire(lambda o, t, on: o.observe_eyes(t, True, on), 7) is None
    fired = _fire(lambda o, t, on: o.observe_eyes(t, True, on), 13)
    assert fired is not None and 9.8 <= fired <= 10.6


def test_phone_shake_needs_4s():
    assert _fire(lambda o, t, on: o.on_pickup(t) if on else None, 2) is None
    assert _fire(lambda o, t, on: o.on_pickup(t) if on else None, 6) is not None
