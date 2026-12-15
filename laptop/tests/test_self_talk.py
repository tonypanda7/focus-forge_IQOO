"""Tests for self-talk vs conversation, gesture cues and the beep nudge.

These encode the behaviours the user described:
  * talking aloud while solving = thinking (blue), not distracted
  * talking with someone / gesturing out to a person = distracted
  * eyes closed briefly = thinking; eyes closed a long time = nudge (drowsy)
  * blank staring a long time = nudge (blank)
"""

from __future__ import annotations

from focusproof.llm_judge import Window


def win(**kw) -> Window:
    base = dict(frames=50, face_pct=95, gaze_on_work_pct=50, max_faces=1)
    base.update(kw)
    return Window(**base)


def verdict(w: Window) -> str:
    return w.hint().split()[0]


# ------------------------------------------------------- self-talk vs people


def test_self_talk_while_solving_is_thinking():
    w = win(
        gaze_on_work_pct=55,
        mouth_changes=10, mouth_active_pct=45,
        hand_near_face_pct=40, hand_near_work_pct=30, hand_extended_pct=0,
        max_faces=1,
    )
    assert verdict(w) in ("thinking", "studying", "focused")


def test_conversation_with_second_face_is_distracted():
    w = win(gaze_on_work_pct=40, mouth_changes=12, max_faces=2)
    assert verdict(w) == "distracted"


def test_talking_while_gesturing_out_is_distracted():
    w = win(gaze_on_work_pct=30, mouth_changes=12, mouth_active_pct=55,
            hand_extended_pct=40, hand_movement_avg=0.4)
    assert verdict(w) == "distracted"


def test_mouth_open_alone_does_not_make_distracted():
    # Reading aloud to yourself: mouth open, but hand on the page and eyes down.
    w = win(gaze_on_work_pct=50, mouth_changes=8, mouth_active_pct=60,
            hand_near_work_pct=40, hand_extended_pct=0)
    assert verdict(w) in ("thinking", "studying")


# ------------------------------------------------------------- eyes / blanking


def test_brief_eyes_closed_is_thinking():
    w = win(eyes_closed_pct=15, longest_eyes_closed_s=3, hand_near_face_pct=20)
    assert verdict(w) in ("thinking", "studying")
    assert w.nudge() is None


def test_long_eyes_closed_is_sleeping():
    w = win(eyes_closed_pct=70, longest_eyes_closed_s=12, gaze_on_work_pct=10)
    # The hint names the reason; either wording counts as "not focused".
    assert verdict(w) in ("sleeping", "distracted")
    assert w.nudge() == "sleeping"


def test_brief_eyes_closed_is_never_drowsy():
    """Blinks and short closures must never be flagged."""
    for secs in (0.2, 0.5, 1.0, 2.0, 5.0):
        w = win(eyes_closed_pct=10, longest_eyes_closed_s=secs, gaze_on_work_pct=50)
        assert w.nudge() != "sleeping", f"{secs}s closure wrongly flagged"
        assert verdict(w) != "distracted", f"{secs}s closure wrongly distracted"


def test_blank_staring_is_nudge():
    w = win(gaze_on_work_pct=5, longest_away_s=15, mouth_active_pct=0)
    assert verdict(w) == "distracted"
    assert w.nudge() == "blank"


def test_normal_study_has_no_nudge():
    w = win(gaze_on_work_pct=60, longest_away_s=1)
    assert verdict(w) == "studying"
    assert w.nudge() is None


def test_hand_to_chin_is_thinking():
    w = win(gaze_on_work_pct=20, hand_near_face_pct=35)
    assert verdict(w) == "thinking"


def test_judge_thinking_must_suppress_nudge():
    """Regression: a no-face stretch must not beep while the judge says thinking.

    This mirrors the guard in server._handle_frame: when the judge reports
    studying/thinking and the orb is not distracted, no beep kind is produced.
    """
    def nudge_kind(state_value: str, judge_ok: bool, judge_verdict: str, window: Window):
        if judge_ok and judge_verdict in ("studying", "thinking") and state_value != "distracted":
            return None
        kind = window.nudge()
        if state_value == "distracted":
            kind = kind or "distracted"
        return kind

    blank = win(gaze_on_work_pct=0, longest_away_s=20)  # looks like blank staring
    assert blank.nudge() == "blank"  # the raw window would beep
    assert nudge_kind("focused", True, "thinking", blank) is None  # judge overrides
    assert nudge_kind("distracted", True, "distracted", blank) == "blank"
