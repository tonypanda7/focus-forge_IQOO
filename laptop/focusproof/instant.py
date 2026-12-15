"""Instant, rule-based overrides for facts that need no LLM reasoning.

The LLM gives good judgement but costs ~2 s and only updates every ~6-8 s. Some
facts do not need judgement at all:

  * a second person has come into frame  -> distraction, immediately
  * the phone was picked up / is being shaken -> distraction, immediately

These must show within ~1-2 s, so they bypass the model entirely while they hold.
When the evidence stops they release at once and the LLM resumes its judgement.

Kept pure so it is unit-testable and portable.
"""

from __future__ import annotations

from dataclasses import dataclass


@dataclass
class InstantConfig:
    # A second face must be present this long before overriding (avoids a
    # stranger walking past in the background for one frame).
    second_face_s: float = 1.0
    # After the second person leaves, keep the state this long so it does not
    # flicker back to blue the instant they turn away.
    second_face_hold_s: float = 3.0
    # A pickup/shake event is honoured for this long.
    pickup_hold_s: float = 6.0


class InstantOverrides:
    """Tracks short-lived, unambiguous distraction evidence."""

    def __init__(self, config: InstantConfig | None = None) -> None:
        self.config = config or InstantConfig()
        self._second_face_since: float | None = None
        self._second_face_until: float = -1.0
        self._pickup_until: float = -1.0
        self._reason = ""

    # ------------------------------------------------------------------ input

    def observe_faces(self, t: float, faces: int) -> None:
        if faces >= 2:
            if self._second_face_since is None:
                self._second_face_since = t
            # Once it has persisted, keep refreshing the hold window.
            if t - self._second_face_since >= self.config.second_face_s:
                self._second_face_until = t + self.config.second_face_hold_s
        else:
            self._second_face_since = None

    def on_pickup(self, t: float) -> None:
        self._pickup_until = t + self.config.pickup_hold_s

    # ----------------------------------------------------------------- output

    def active(self, t: float) -> str | None:
        """Reason string while an override holds, else None."""
        if t < self._pickup_until:
            return "Phone picked up"
        if self._second_face_since is not None and t - self._second_face_since >= self.config.second_face_s:
            return "Another person is here"
        if t < self._second_face_until:
            return "Another person is here"
        return None

    def reset(self) -> None:
        self._second_face_since = None
        self._second_face_until = -1.0
        self._pickup_until = -1.0
