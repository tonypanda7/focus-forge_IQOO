"""Regression: a frame with no face must not inflate the eyes-closed timer."""

from __future__ import annotations

from types import SimpleNamespace

from focusproof.llm_judge import EYES_CLOSED_LONG_S, LlmJudge


def obs(face=True, ear=0.3):
    return SimpleNamespace(
        face=face, ear=ear, mouth_open=0.0, faces=1 if face else 0,
        picked_up=False, hand_near_face=False, hand_near_work=False,
        hand_extended=False, hand_movement=0.0, head_motion=0.0,
    )


def test_no_face_does_not_count_as_eyes_closed():
    j = LlmJudge(interval_s=999)
    # 60 s of frames with nobody in view.
    for i in range(300):
        j.feed(obs(face=False), i * 0.2, False, False)
    assert j.window().longest_eyes_closed_s < 1.0


def test_close_then_open_resets_timer():
    j = LlmJudge(interval_s=999)
    t = 0.0
    for _ in range(20):  # 4 s closed
        j.feed(obs(face=True, ear=0.1), t, False, False)
        t += 0.2
    for _ in range(10):  # then open
        j.feed(obs(face=True, ear=0.3), t, True, False)
        t += 0.2
    assert j.window().longest_eyes_closed_s < 5.0


def test_genuine_long_closure_is_detected():
    j = LlmJudge(interval_s=999)
    t = 0.0
    for _ in range(int(EYES_CLOSED_LONG_S / 0.2) + 10):
        j.feed(obs(face=True, ear=0.1), t, False, False)
        t += 0.2
    assert j.window().longest_eyes_closed_s >= EYES_CLOSED_LONG_S
