"""The judge must never be told about eye-closure, so it cannot cite it.

Blinks made `eyes_closed` non-zero in most windows, and the model then explained
every verdict with "eyes closed briefly". The signal is no longer sent.
"""

from __future__ import annotations

from focusproof.llm_judge import Window


def test_prompt_contains_no_eye_closed_data():
    w = Window(frames=30, seconds=6, eyes_closed_pct=13, longest_eyes_closed_s=3)
    prompt = w.as_prompt().lower()
    assert "eyes_closed" not in prompt
    assert "longest_closed" not in prompt


def test_system_prompt_never_mentions_closed_eyes():
    from focusproof.llm_judge import SYSTEM_PROMPT

    text = SYSTEM_PROMPT.lower()
    assert "eyes closed" not in text
    assert "closed" not in text
