"""Second person and phone pickup must show within seconds, bypassing the LLM."""

from __future__ import annotations

from focusproof.instant import InstantConfig, InstantOverrides


def test_brief_pickup_is_tolerated():
    """A momentary knock or lift is ignored."""
    o = InstantOverrides()
    o.on_pickup(10.0)
    assert o.active(10.0) is None
    assert o.active(13.0) is None  # still under the 4 s grace


def test_sustained_pickup_becomes_distraction():
    o = InstantOverrides()
    for i in range(25):  # repeated reports while shaking ~5 s
        o.on_pickup(i * 0.2)
    assert o.active(5.0) == "Phone picked up"


def test_reset_clears_overrides():
    o = InstantOverrides()
    for i in range(30):
        o.on_pickup(i * 0.2)  # sustained shaking would be red
    o.reset()
    assert o.active(5.0) is None


def test_second_person_is_not_deterministic():
    """Second person is decided by the AI, not by a hard rule here."""
    assert not hasattr(InstantOverrides(), "observe_faces")


# --------------------------------------------------------------- dancing/motion


def _feed_motion(o: InstantOverrides, value: float, seconds: float, step: float = 0.2) -> float | None:
    """Feed constant motion at 5 fps; return the time it first goes red."""
    t, fired = 0.0, None
    while t < seconds:
        o.observe_motion(t, value)
        if o.active(t) is not None and fired is None:
            fired = t
        t += step
    return fired


def test_dancing_goes_red_after_5s():
    o = InstantOverrides()
    fired = _feed_motion(o, 0.95, 9.0)
    assert fired is not None
    assert 4.8 <= fired <= 5.6, f"dancing took {fired}s, want ~5s"


def test_normal_posture_shift_is_not_dancing():
    # Moving ~50 px/frame at 480 wide reads ~0.42: a big posture shift, not dancing.
    o = InstantOverrides()
    assert _feed_motion(o, 0.42, 10.0) is None


def test_reading_is_not_dancing():
    o = InstantOverrides()
    assert _feed_motion(o, 0.1, 6.0) is None


def test_brief_shake_is_not_dancing():
    o = InstantOverrides()
    # 1.5 s of strong motion, then still: below the 2 s motion_s threshold.
    for i in range(8):
        o.observe_motion(i * 0.2, 0.7)
    assert o.active(1.6) is None
    for i in range(8, 40):
        o.observe_motion(i * 0.2, 0.1)
    assert o.active(7.8) is None


def test_motion_reason_text():
    o = InstantOverrides()
    _feed_motion(o, 0.95, 7.0)
    assert o.active(5.2) == "High motion"


def test_hand_wave_motion_alone_triggers():
    o = InstantOverrides()
    t, fired = 0.0, None
    while t < 8.0:
        o.observe_motion(t, 0.0, 0.95)  # hands only
        if o.active(t) is not None and fired is None:
            fired = t
        t += 0.2
    assert fired is not None and 4.8 <= fired <= 5.6


def test_brief_wave_is_not_high_motion():
    o = InstantOverrides()
    t = 0.0
    while t < 3.0:  # 3 s only
        o.observe_motion(t, 0.0, 0.95)
        t += 0.2
    assert o.active(3.0) is None
