"""Drift-pattern suggestion (F14) and sample history.

The PRD demo uses *clearly labelled sample history*: a small set of past
sessions where focus predictably drops at a given minute. We generate that,
compare it with the current session, and suggest a break shortly before the
usual drop appears.

This is deliberately simple and offline. Real usage would append each finished
session to the store; for the prototype we seed it.
"""

from __future__ import annotations

import json
import random
import time
from dataclasses import dataclass
from pathlib import Path

DATA_DIR = Path(__file__).resolve().parent.parent / "data"
HISTORY_PATH = DATA_DIR / "sample_history.json"


@dataclass
class DropPoint:
    minute: int
    focus: float  # 0..100 fraction of focus in that 5-minute bucket


def _make_sample_history() -> list[dict]:
    """Five labelled sessions with a drop around minute 30-35."""
    rng = random.Random(7)
    sessions = []
    for s in range(5):
        drop_min = 30 + rng.choice([-2, -1, 1, 2])
        buckets = []
        for minute in range(0, 60, 5):
            base = 92 + rng.randint(-5, 4)
            if minute >= drop_min:
                base -= 35 + rng.randint(-8, 8)  # focus drops after the usual point
            buckets.append(DropPoint(minute, max(5, min(100, base))))
        sessions.append(
            {
                "id": f"sample-{s + 1}",
                "label": "SAMPLE",
                "date": time.strftime("%Y-%m-%d", time.localtime()) if s == 0 else f"2026-12-{10 + s:02d}",
                "duration_min": 60,
                "buckets": [{"minute": b.minute, "focus": b.focus} for b in buckets],
                "drop_minute": drop_min,
            }
        )
    return sessions


def load_history() -> list[dict]:
    if HISTORY_PATH.exists():
        return json.loads(HISTORY_PATH.read_text())
    history = _make_sample_history()
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    HISTORY_PATH.write_text(json.dumps(history, indent=2))
    return history


def suggest_break(elapsed_min: float) -> dict:
    """Return a suggestion if the usual drop is close, plus the mean drop point."""
    history = load_history()
    drops = [s["drop_minute"] for s in history]
    if not drops:
        return {"suggest": False, "mean_drop_minute": None, "reason": "No history yet", "history": history}
    mean_drop = sum(drops) / len(drops)
    lead = 3  # minutes of warning before the usual drop
    due = mean_drop - lead <= elapsed_min < mean_drop + 1
    return {
        "suggest": due,
        "mean_drop_minute": round(mean_drop, 1),
        "reason": f"Focus usually drops around minute {round(mean_drop)}; a break now keeps it up."
        if due
        else f"Typical drop is around minute {round(mean_drop)}.",
        "history": history,
    }
