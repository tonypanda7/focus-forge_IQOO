"""Tests for the LLM judge's parsing/windowing and the orb hysteresis."""

from __future__ import annotations

from types import SimpleNamespace

from focusproof.intent import IntentCombiner, OrbState
from focusproof.llm_judge import LlmJudge, Verdict, _extract_json


def obs(face=True, ear=0.3, mouth=0.0, faces=1, picked=False):
    return SimpleNamespace(face=face, ear=ear, mouth_open=mouth, faces=faces, picked_up=picked)


# ---------------------------------------------------------------- JSON parsing


def test_extracts_json_from_prose():
    text = 'Sure! Here you go:\n{"verdict":"studying","confidence":0.9,"why":"reading"}\nHope that helps.'
    assert _extract_json(text)["verdict"] == "studying"


def test_extract_handles_nested_and_garbage():
    assert _extract_json('{"a":{"b":1}}')["a"]["b"] == 1
    assert _extract_json("no json here") is None
    assert _extract_json("{bad json}") is None


# --------------------------------------------------------------------- window


def test_window_aggregates_signals():
    j = LlmJudge(interval_s=0.01)
    t = 0.0
    for i in range(10):
        j.feed(obs(face=i < 7), t + i * 0.1, gaze_on_work=i < 4, head_turned=i >= 6)
    w = j.window()
    assert w.frames == 10
    assert w.face_pct == 70.0
    assert w.gaze_on_work_pct == 40.0
    assert w.head_turned_pct == 40.0


def test_window_speaking_and_second_face_cues():
    j = LlmJudge(interval_s=0.01)
    for i in range(8):
        j.feed(obs(mouth=0.2 if i % 2 else 0.0, faces=2), float(i), False, False)
    w = j.window()
    assert w.max_faces == 2
    assert w.mouth_changes >= 3


def test_judge_unavailable_is_graceful(monkeypatch):
    j = LlmJudge()
    j.available = False
    v = j.judge()
    assert isinstance(v, Verdict)
    assert v.ok is False


def test_judge_parses_good_model_reply(monkeypatch):
    j = LlmJudge()
    j.available = True
    j.feed(obs(), 0.0, True, False)

    class FakeResp:
        def __enter__(self):
            return self

        def __exit__(self, *a):
            return False

        def read(self):
            import json

            return json.dumps(
                {"response": '{"verdict":"distracted","confidence":0.8,"why":"talking"}'}
            ).encode()

    monkeypatch.setattr("urllib.request.urlopen", lambda *a, **k: FakeResp())
    v = j.judge()
    assert v.ok and v.verdict == "distracted" and v.why == "talking"


def test_judge_bad_reply_not_ok(monkeypatch):
    j = LlmJudge()
    j.available = True
    j.feed(obs(), 0.0, True, False)

    class FakeResp:
        def __enter__(self):
            return self

        def __exit__(self, *a):
            return False

        def read(self):
            import json

            return json.dumps({"response": "The person seems distracted"}).encode()

    monkeypatch.setattr("urllib.request.urlopen", lambda *a, **k: FakeResp())
    v = j.judge()
    assert v.ok is False  # prose without JSON -> caller falls back to rules


# ----------------------------------------------------------------- hysteresis


def test_thinking_stays_blue():
    c = IntentCombiner()
    for _ in range(5):
        s = c.on_verdict("thinking", 0.8, "looking away to think")
    assert s is OrbState.FOCUSED


def test_studying_with_glances_stays_blue():
    c = IntentCombiner()
    assert c.on_verdict("studying", 0.9, "reading") is OrbState.FOCUSED


def test_single_distracted_verdict_does_not_go_red():
    c = IntentCombiner()
    s = c.on_verdict("distracted", 0.9, "glanced away")
    assert s is OrbState.DRIFTING  # amber, not red


def test_sustained_distraction_goes_red_then_recovers():
    c = IntentCombiner()
    c.on_verdict("distracted", 0.9, "talking")
    assert c.on_verdict("distracted", 0.9, "talking") is OrbState.DISTRACTED
    assert c.state is OrbState.DISTRACTED
    # One calm verdict is enough to return to blue: a brief shake must clear
    # as soon as the next judgement says focused.
    assert c.on_verdict("studying", 0.9, "back to work") is OrbState.FOCUSED


def test_strong_cue_escalates_faster():
    c = IntentCombiner()
    # A second face is a strong cue: one verdict reaches red.
    assert c.on_verdict("distracted", 0.9, "someone talking", strong_cue=True) is OrbState.DISTRACTED


def test_pause_holds_break_state():
    c = IntentCombiner()
    c.pause("Call from starred contact")
    assert c.state is OrbState.BREAK
    assert c.on_verdict("distracted", 1.0, "x") is OrbState.BREAK
    c.resume()
    assert c.state is OrbState.FOCUSED
