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
    # A pickup/shake event is tolerated for this long before it counts as
    # distraction: a brief knock or lift is not "off task".
    pickup_grace_s: float = 4.0
    # Once it counts, keep the orb red this long.
    pickup_hold_s: float = 6.0
    # Sustained body movement (head shaking, hand waving, dancing) that must
    # hold this long before it counts, and how long it stays red afterwards.
    motion_s: float = 5.0
    motion_hold_s: float = 3.0
    # Per-frame movement (0..1) above this counts as "moving a lot". Head and
    # hand motion are combined, so either one shaking/waving is enough.
    motion_threshold: float = 0.5
    # How long a pause inside a wave may last before the streak restarts.
    motion_grace_s: float = 0.8
    # Eyes closed this long is sleeping: a deterministic rule, no model needed.
    asleep_s: float = 10.0
    asleep_hold_s: float = 3.0


class InstantOverrides:
    """Tracks short-lived, unambiguous distraction evidence."""

    def __init__(self, config: InstantConfig | None = None) -> None:
        self.config = config or InstantConfig()
        self._pickup_started: float | None = None
        self._pickup_until: float = -1.0
        self._moving_since: float | None = None
        self._moving_until: float = -1.0
        self._last_moving_at: float = -1.0
        self._closed_since: float | None = None
        self._asleep_until: float = -1.0
        self._reason = ""

    # ------------------------------------------------------------------ input

    def on_pickup(self, t: float) -> None:
        """Note a pickup/shake. Only counts once it has lasted pickup_grace_s."""
        if self._pickup_started is None:
            self._pickup_started = t
        if t - self._pickup_started >= self.config.pickup_grace_s:
            self._pickup_until = t + self.config.pickup_hold_s

    def clear_pickup(self, t: float) -> None:
        """The phone is still again: reset the grace timer."""
        if t >= self._pickup_until:
            self._pickup_started = None

    def observe_eyes(self, t: float, face: bool, closed: bool) -> None:
        """Deterministic rule: eyes shut for 10 s is sleeping.

        A blink or short closure never counts; the timer starts only while a
        face is seen with the eyes closed, and stops the moment they open.
        """
        if face and closed:
            if self._closed_since is None:
                self._closed_since = t
            if t - self._closed_since >= self.config.asleep_s:
                self._asleep_until = t + self.config.asleep_hold_s
        else:
            self._closed_since = None

    def observe_motion(self, t: float, head_motion: float, hand_motion: float = 0.0) -> None:
        """Feed per-frame movement (0..1). Head *or* hand motion counts.

        The streak advances while the combined motion stays above the threshold
        and only breaks after a short grace, so the small pauses inside a wave
        do not reset a genuine 4 s shake.
        """
        moving = max(head_motion, hand_motion) >= self.config.motion_threshold
        if moving:
            if self._moving_since is None:
                self._moving_since = t
            self._last_moving_at = t
            if t - self._moving_since >= self.config.motion_s:
                self._moving_until = t + self.config.motion_hold_s
        else:
            # Keep the streak alive for a short grace between movements.
            if self._moving_since is not None and (t - self._last_moving_at) > self.config.motion_grace_s:
                if t >= self._moving_until:
                    self._moving_since = None

    # ----------------------------------------------------------------- output

    def active(self, t: float) -> str | None:
        """Reason string while an override holds, else None."""
        if t < self._pickup_until:
            return "Phone picked up"
        if (self._closed_since is not None and t - self._closed_since >= self.config.asleep_s) or t < self._asleep_until:
            return "Sleeping"
        if self._moving_since is not None and t - self._moving_since >= self.config.motion_s:
            return "High motion"
        if t < self._moving_until:
            return "High motion"
        return None

    def reset(self) -> None:
        self._pickup_started = None
        self._pickup_until = -1.0
        self._moving_since = None
        self._moving_until = -1.0
        self._last_moving_at = -1.0
        self._closed_since = None
        self._asleep_until = -1.0
