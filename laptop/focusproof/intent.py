"""Turn LLM verdicts into orb state, with hysteresis.

The LLM answers every ~10 s. This combiner enforces the product rules:

  * "studying" and "thinking" both keep the orb blue — looking away, looking
    down at a book, and glancing around are normal focus behaviour.
  * "distracted" must be seen for a sustained run before the orb goes red; a
    single verdict is not enough.
  * Two or more faces, or a picked-up phone, are strong social/physical cues
    that can escalate faster.
  * The orb returns to blue after `recover_s` of non-distracted evidence.

Kept separate from the engine so it can be unit-tested without a model.
"""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum


class OrbState(str, Enum):
    FOCUSED = "focused"
    DRIFTING = "drifting"
    DISTRACTED = "distracted"
    BREAK = "break"


@dataclass
class JudgeConfig:
    # Consecutive "distracted" verdicts needed before the orb turns red.
    red_after_hits: int = 2
    # A strong cue (second face / phone pickup) counts double toward red.
    strong_cue_weight: int = 2
    # Non-distracted verdicts needed to go back to blue from red. One is enough:
    # a brief shake should clear as soon as the next calm judgement arrives.
    recover_hits: int = 1
    # Show amber as soon as one scattered verdict arrives (before red).
    amber_on_first: bool = True


class IntentCombiner:
    def __init__(self, config: JudgeConfig | None = None) -> None:
        self.config = config or JudgeConfig()
        self.state = OrbState.FOCUSED
        self.reason = ""
        self.why = ""
        self._distract_run = 0
        self._calm_run = 0
        self._paused = False

    # --------------------------------------------------------------- lifecycle

    def pause(self, reason: str) -> None:
        self._paused = True
        self.state = OrbState.BREAK
        self.reason = reason

    def resume(self) -> None:
        self._paused = False
        self.state = OrbState.FOCUSED
        self.reason = ""
        self.why = ""
        self._distract_run = 0
        self._calm_run = 0

    # ------------------------------------------------------------------ input

    def on_verdict(self, verdict: str, confidence: float, why: str, strong_cue: bool = False) -> OrbState:
        if self._paused:
            return self.state

        if verdict == "distracted":
            self._calm_run = 0
            self._distract_run += self.config.strong_cue_weight if strong_cue else 1
            self.why = why
            if self._distract_run >= self.config.red_after_hits:
                self.state = OrbState.DISTRACTED
                self.reason = why or "Distracted"
            elif self.config.amber_on_first:
                self.state = OrbState.DRIFTING
                self.reason = why or "Check in"
            return self.state

        # studying / thinking / anything else: calmer evidence
        self._distract_run = 0
        self._calm_run += 1
        if self.state == OrbState.DISTRACTED:
            if self._calm_run >= self.config.recover_hits:
                self.state = OrbState.FOCUSED
                self.reason = ""
                self.why = ""
        else:
            self.state = OrbState.FOCUSED
            self.reason = ""
        if verdict == "thinking":
            self.why = why or "Thinking"
        elif confidence >= 0:
            self.why = why
        return self.state

    # --------------------------------------------------------------- readouts

    def snapshot(self) -> dict:
        return {
            "state": self.state.value,
            "reason": self.reason,
            "why": self.why,
            "distract_run": self._distract_run,
            "calm_run": self._calm_run,
        }
