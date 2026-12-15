"""Tests for tolerant JSON parsing of truncated model replies."""

from __future__ import annotations

from focusproof.llm_judge import _extract_json


def test_truncated_why_is_recovered():
    # A small num_predict can cut the reply off mid-string.
    text = '{"verdict": "thinking", "confidence": 0.8, "why": "eyes closed briefly, mouth'
    data = _extract_json(text)
    assert data is not None
    assert data["verdict"] == "thinking"


def test_truncated_mid_number():
    text = '{"verdict": "distracted", "confidence": 0.'
    data = _extract_json(text)
    assert data is not None
    assert data["verdict"] == "distracted"


def test_complete_json_still_parses():
    data = _extract_json('{"verdict":"studying","confidence":0.9,"why":"reading"}')
    assert data == {"verdict": "studying", "confidence": 0.9, "why": "reading"}


def test_garbage_returns_none():
    assert _extract_json("The user seems focused.") is None
    assert _extract_json("") is None


def test_truncated_missing_final_brace():
    text = '{"verdict": "studying", "confidence": 0.7, "why": "calm"'
    data = _extract_json(text)
    assert data is not None and data["verdict"] == "studying"
