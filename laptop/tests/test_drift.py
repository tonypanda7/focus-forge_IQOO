"""Tests for the drift-pattern suggestion (F14)."""

from __future__ import annotations

from focusproof.drift import load_history, suggest_break


def test_sample_history_is_labelled():
    history = load_history()
    assert len(history) >= 3
    assert all(s["label"] == "SAMPLE" for s in history)
    assert all(len(s["buckets"]) >= 6 for s in history)


def test_suggests_before_usual_drop():
    mean = suggest_break(0)["mean_drop_minute"]
    assert mean
    assert suggest_break(mean - 2)["suggest"] is True
    assert suggest_break(5)["suggest"] is False
    assert suggest_break(mean + 10)["suggest"] is False
