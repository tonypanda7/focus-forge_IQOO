"""Second person and phone pickup must show within seconds, bypassing the LLM."""

from __future__ import annotations

from focusproof.instant import InstantConfig, InstantOverrides


def test_second_person_fires_within_1s():
    o = InstantOverrides()
    assert o.active(0.0) is None
    o.observe_faces(0.0, 2)
    assert o.active(0.5) is None  # not yet persisted
    o.observe_faces(1.0, 2)
    assert o.active(1.0) == "Another person is here"
    assert o.active(5.0) == "Another person is here"


def test_second_person_releases_after_hold():
    o = InstantOverrides(InstantConfig(second_face_hold_s=3.0))
    o.observe_faces(0.0, 2)
    o.observe_faces(1.0, 2)
    assert o.active(1.0) is not None
    o.observe_faces(2.0, 1)  # person left
    assert o.active(2.5) is not None  # brief hold, no flicker
    assert o.active(6.0) is None  # released


def test_single_frame_stranger_does_not_fire():
    o = InstantOverrides()
    o.observe_faces(0.0, 2)  # someone walks past for one frame
    o.observe_faces(0.2, 1)
    assert o.active(1.0) is None


def test_pickup_is_instant():
    o = InstantOverrides()
    o.on_pickup(10.0)
    assert o.active(10.0) == "Phone picked up"
    assert o.active(15.0) == "Phone picked up"
    assert o.active(17.0) is None  # released after hold


def test_reset_clears_overrides():
    o = InstantOverrides()
    o.observe_faces(0.0, 2)
    o.observe_faces(1.0, 2)
    o.on_pickup(1.0)
    o.reset()
    assert o.active(2.0) is None
