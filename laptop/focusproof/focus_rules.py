"""
FocusProof focus rules.

Pure logic, no MediaPipe / FastAPI / numpy imports, so this module can be
ported to Kotlin on the phone later (PRD section 2: "Keep focus rules in one
module so they can be ported to the phone later").

All durations are in seconds, all angles in degrees. The engine is driven by a
monotonic clock supplied by the caller, which makes it fully deterministic and
unit-testable.
"""

from __future__ import annotations

import math
from dataclasses import dataclass, field
from enum import Enum


class Label(str, Enum):
    """Raw per-frame observations before temporal smoothing."""

    FOCUSED = "focused"
    NO_FACE = "No face"
    HEAD_TURNED = "Head turned"
    EYES_OFF = "Eyes off work area"
    EYES_CLOSED = "Eyes closed"
    PICKED_UP = "Phone picked up"


class State(str, Enum):
    """States sent to the phone in the `state` message."""

    FOCUSED = "focused"
    DRIFTING = "drifting"
    DISTRACTED = "distracted"
    BREAK = "break"


# Reason labels surfaced to the user (PRD section 5 table, right column).
REASON_AWAY = "Away from desk"
REASON_LOOKING_AWAY = "Looking away"
REASON_DROWSY = "Drowsy"
REASON_PICKED_UP = "Phone picked up"

# Per-signal debounce thresholds from the PRD, in seconds.
NO_FACE_S = 5.0
HEAD_TURNED_S = 5.0
EYES_OFF_S = 5.0
EYES_CLOSED_S = 30.0  # a blink or short blink-run must never count
RETURN_S = 2.0  # back to blue after 2 s of normal behaviour
HEAD_TURN_LIMIT_DEG = 30.0

# Extra tuning kept out of the PRD to make the orb readable on camera.
DRIFT_AFTER_S = 2.0  # amber "drifting" before turning red
DISTRACTED_AFTER_S = 6.0  # sustained distraction -> red


@dataclass(frozen=True)
class WorkMode:
    """F12: each work mode calibrates what counts as focused."""

    key: str
    name: str
    eyes_off_deg: float

    @staticmethod
    def screen() -> "WorkMode":
        return WorkMode("screen", "Screen", eyes_off_deg=20.0)

    @staticmethod
    def book() -> "WorkMode":
        return WorkMode("book", "Book", eyes_off_deg=28.0)

    @staticmethod
    def writing() -> "WorkMode":
        return WorkMode("writing", "Writing", eyes_off_deg=24.0)

    @staticmethod
    def from_key(key: str) -> "WorkMode":
        return {
            "screen": WorkMode.screen(),
            "book": WorkMode.book(),
            "writing": WorkMode.writing(),
        }.get(key, WorkMode.screen())


@dataclass
class Observation:
    """One analysed frame, already normalised by the vision layer.

    Angles are relative to the calibrated neutral pose (0 = looking straight
    at the work area). `eye_offset` is the distance of the iris from the
    calibrated neutral eye position, normalised by eye width (0 = neutral,
    1 = at the eye corner). `face` is False when no face was detected.
    """

    face: bool = True
    yaw: float = 0.0
    pitch: float = 0.0
    roll: float = 0.0
    ear: float = 0.3  # eye aspect ratio, ~0.3 open, <0.19 closed
    eye_offset: float = 0.0
    picked_up: bool = False
    # Extra cues used by the LLM judge (not by the legacy thresholds):
    faces: int = 1  # number of faces in frame (2+ suggests another person)
    mouth_open: float = 0.0  # 0..1, open jaw; varies while speaking
    # Hand/gesture cues, set by the vision layer:
    hand_near_face: bool = False  # hand by the chin/cheek: thinking
    hand_near_work: bool = False  # hand over the page/desk: engaged
    hand_extended: bool = False  # hand out to the side: possibly gesturing to someone
    hand_movement: float = 0.0  # 0..1 palm movement since last sample
    # Body/head motion (dancing, shaking, nodding, swaying). 0..1.
    head_motion: float = 0.0
    head_bbox: tuple[float, float, float, float] = (0.0, 0.0, 0.0, 0.0)  # x0,y0,x1,y1


@dataclass
class Calibration:
    """Neutral pose captured during the 30 s calibration (F2)."""

    yaw: float = 0.0
    pitch: float = 0.0
    roll: float = 0.0
    ear: float = 0.3
    eye_x: float = 0.5
    eye_y: float = 0.5
    samples: int = 0

    def add(self, obs: Observation, eye_x: float, eye_y: float) -> None:
        n = self.samples
        self.yaw = (self.yaw * n + obs.yaw) / (n + 1)
        self.pitch = (self.pitch * n + obs.pitch) / (n + 1)
        self.roll = (self.roll * n + obs.roll) / (n + 1)
        self.ear = (self.ear * n + obs.ear) / (n + 1)
        self.eye_x = (self.eye_x * n + eye_x) / (n + 1)
        self.eye_y = (self.eye_y * n + eye_y) / (n + 1)
        self.samples = n + 1

    @property
    def ready(self) -> bool:
        return self.samples >= 5


@dataclass
class EngineConfig:
    work_mode: WorkMode = field(default_factory=WorkMode.screen)
    no_face_s: float = NO_FACE_S
    head_turned_s: float = HEAD_TURNED_S
    eyes_off_s: float = EYES_OFF_S
    eyes_closed_s: float = EYES_CLOSED_S
    return_s: float = RETURN_S
    head_turn_limit_deg: float = HEAD_TURN_LIMIT_DEG
    drift_after_s: float = DRIFT_AFTER_S
    distracted_after_s: float = DISTRACTED_AFTER_S


@dataclass
class Snapshot:
    """Result of one tick: what the phone and dashboard should show."""

    state: State
    reason: str
    label: Label
    focus_percent: float
    distracted_for: float  # seconds of continuous distraction
    focus_streak: int  # completed distraction episodes (for music prompt)
    events: list[str] = field(default_factory=list)


def _dist(a: float, b: float) -> float:
    return abs(a - b)


class FocusEngine:
    """Temporal state machine implementing PRD section 5.

    Rules:
      * A signal must persist for its debounce window before it fires:
        no face 5 s, head turned 5 s, eyes off 5 s, eyes closed 3 s.
      * Accelerometer pickup fires immediately.
      * Return to blue after 2 s of normal behaviour.
      * Focus % = focused time / session time, excluding breaks and calls and
        excluding time while the link is down ("reconnecting").
    """

    def __init__(self, config: EngineConfig | None = None) -> None:
        self.config = config or EngineConfig()
        self.calibration = Calibration()
        self.paused = False  # breaks and calls pause the session
        self.state = State.FOCUSED
        self.reason = ""

        # Per-signal "seen since" timestamps; None means not currently seen.
        self._seen_since: dict[Label, float | None] = {lbl: None for lbl in Label}
        self._normal_since: float | None = None
        self._last_t: float | None = None

        # Distraction episode tracking.
        self._bad_since: float | None = None
        self._focus_streak = 0
        self._events: list[str] = []

        # Focus accounting.
        self.session_start: float | None = None
        self._focused_time = 0.0
        self._counted_time = 0.0

    # ---------------------------------------------------------------- drivers

    def start(self, t: float) -> None:
        self.session_start = t
        self._last_t = t

    def set_mode(self, mode: WorkMode) -> None:
        self.config.work_mode = mode

    def pause(self, t: float, reason: str) -> list[str]:
        """Pause for a break or a starred call (F5). Time is not counted."""
        if self.paused:
            return []
        self._accrue(t)
        self.paused = True
        self.state = State.BREAK
        self.reason = reason
        return self._event(t, reason)

    def resume(self, t: float) -> list[str]:
        if not self.paused:
            return []
        self._accrue(t)  # consume the paused span while still paused
        self.paused = False
        self.state = State.FOCUSED
        self.reason = ""
        self._bad_since = None
        self._reset_signals()
        return self._event(t, "Session resumed")

    def tick(self, t: float, obs: Observation) -> Snapshot:
        """Feed one observation. Returns the state to broadcast."""
        if self._last_t is None:
            self._last_t = t
        if self.session_start is None:
            self.session_start = t

        label = self._classify(obs)
        self._update_signals(t, label)

        if not self.paused:
            self._accrue(t, counting=self.state != State.BREAK)
            self._update_state(t, label)
        self._last_t = t

        return Snapshot(
            state=self.state,
            reason=self.reason,
            label=label,
            focus_percent=round(self.focus_percent, 1),
            distracted_for=round(t - self._bad_since, 1) if self._bad_since else 0.0,
            focus_streak=self._focus_streak,
            events=self._pop_events(),
        )

    def mark_link_down(self, t: float) -> None:
        """Link dropped: show Reconnecting and stop counting time."""
        self._accrue(t)
        self._last_t = t
        self._reset_signals()

    # -------------------------------------------------------------- internals

    def _classify(self, obs: Observation) -> Label:
        if obs.picked_up:
            return Label.PICKED_UP
        if not obs.face:
            return Label.NO_FACE
        if obs.ear < 0.19:
            return Label.EYES_CLOSED
        cal = self.calibration
        yaw = _dist(obs.yaw, cal.yaw)
        pitch = _dist(obs.pitch, cal.pitch)
        if yaw > self.config.head_turn_limit_deg or pitch > self.config.head_turn_limit_deg:
            return Label.HEAD_TURNED
        # Eye offset is computed by the vision layer relative to calibration.
        if obs.eye_offset > self.config.work_mode.eyes_off_deg / 90.0:
            return Label.EYES_OFF
        return Label.FOCUSED

    def _debounce_s(self, label: Label) -> float:
        return {
            Label.NO_FACE: self.config.no_face_s,
            Label.HEAD_TURNED: self.config.head_turned_s,
            Label.EYES_OFF: self.config.eyes_off_s,
            Label.EYES_CLOSED: self.config.eyes_closed_s,
            Label.PICKED_UP: 0.0,
        }.get(label, 0.0)

    def _update_signals(self, t: float, label: Label) -> None:
        for lbl in self._seen_since:
            if lbl == label:
                if self._seen_since[lbl] is None:
                    self._seen_since[lbl] = t
            else:
                self._seen_since[lbl] = None
        if label is Label.FOCUSED:
            if self._normal_since is None:
                self._normal_since = t
        else:
            self._normal_since = None

    def _fired(self, t: float, label: Label) -> bool:
        since = self._seen_since.get(label)
        return since is not None and (t - since) >= self._debounce_s(label)

    def _reason_for(self, label: Label) -> str:
        return {
            Label.NO_FACE: REASON_AWAY,
            Label.HEAD_TURNED: REASON_LOOKING_AWAY,
            Label.EYES_OFF: REASON_LOOKING_AWAY,
            Label.EYES_CLOSED: REASON_DROWSY,
            Label.PICKED_UP: REASON_PICKED_UP,
        }[label]

    def _update_state(self, t: float, label: Label) -> None:
        # Only non-focused signals can "fire"; FOCUSED is the healthy state.
        fired_label = next((lbl for lbl in Label if lbl is not Label.FOCUSED and self._fired(t, lbl)), None)

        if fired_label is not None:
            if self._bad_since is None:
                self._bad_since = t
                self._event(t, self._reason_for(fired_label))
            self.reason = self._reason_for(fired_label)
            # The signal already digested its debounce window; once it fires we
            # show at least amber, then escalate to red after DISTRACTED_AFTER_S.
            elapsed = self._bad_since is not None and (t - self._bad_since) >= self.config.distracted_after_s
            if elapsed or fired_label is Label.PICKED_UP:
                if self.state is not State.DISTRACTED:
                    self._event(t, "Distracted")
                self.state = State.DISTRACTED
            else:
                self.state = State.DRIFTING
            return

        # Nothing fired. Return to blue after 2 s of normal behaviour.
        normal_for = (t - self._normal_since) if self._normal_since is not None else 0.0
        if self.state in (State.DRIFTING, State.DISTRACTED) and normal_for >= self.config.return_s:
            if self.state is State.DISTRACTED:
                self._focus_streak += 1
                self._event(t, "Back to focus")
            self.relax()
        if self._normal_since is not None and normal_for >= self.config.return_s:
            self.state = State.FOCUSED
            self.reason = ""

    def relax(self) -> None:
        self._bad_since = None
        self.state = State.FOCUSED
        self.reason = ""

    def _accrue(self, t: float, counting: bool = True) -> None:
        if self._last_t is None:
            self._last_t = t
            return
        dt = max(0.0, t - self._last_t)
        self._last_t = t  # always advance; excluded time must never be re-counted
        if self.paused or not counting:
            return
        if self.state is State.FOCUSED:
            self._focused_time += dt
        if self.state is not State.BREAK:
            self._counted_time += dt

    def _reset_signals(self) -> None:
        for lbl in self._seen_since:
            self._seen_since[lbl] = None
        self._normal_since = None

    def _event(self, t: float, text: str) -> list[str]:
        stamp = f"{int(t // 60):02d}:{t % 60:04.1f}"
        self._events.append(f"{stamp} {text}")
        return []

    def _pop_events(self) -> list[str]:
        out, self._events = self._events, []
        return out

    # --------------------------------------------------------------- readouts

    @property
    def focus_percent(self) -> float:
        if self._counted_time <= 0:
            return 0.0
        return min(100.0, 100.0 * self._focused_time / self._counted_time)

    @property
    def focus_seconds(self) -> float:
        return self._focused_time

    @property
    def counted_seconds(self) -> float:
        return self._counted_time

    def finalize(self, t: float) -> None:
        self._accrue(t)
        self._last_t = t


def head_angles(landmarks) -> tuple[float, float, float]:
    """Approximate yaw/pitch/roll (degrees) from MediaPipe face landmarks.

    `landmarks` is a sequence of (x, y, z) in normalised image coordinates.
    Uses stable mesh indices: nose tip (1), chin (152), forehead (10),
    left/right face edges (234, 454). Sign conventions are irrelevant because
    calibration stores the neutral pose and the engine compares deltas.
    """
    def p(i):
        x, y, z = landmarks[i]
        return (x - landmarks[1][0], y - landmarks[1][1], z - landmarks[1][2])

    nose_x = landmarks[1][0]
    left_x = landmarks[234][0]
    right_x = landmarks[454][0]
    width = max(1e-6, right_x - left_x)
    yaw = ((nose_x - left_x) / width - 0.5) * 90.0

    eye_mid_y = (landmarks[33][1] + landmarks[263][1]) / 2.0
    chin_y = landmarks[152][1]
    forehead_y = landmarks[10][1]
    h = max(1e-6, chin_y - forehead_y)
    pitch = ((eye_mid_y - forehead_y) / h - 0.5) * 90.0

    roll = math.degrees(math.atan2(landmarks[263][1] - landmarks[33][1],
                                   max(1e-6, landmarks[263][0] - landmarks[33][0])))
    _ = p  # keep helper referenced for clarity
    return yaw, pitch, roll


def eye_aspect_ratio(landmarks) -> float:
    """Eye openness using MediaPipe's standard 6-point EAR formula.

    EAR = (|p2-p6| + |p3-p5|) / (2 * |p1-p4|). Using the full landmark set
    matters: a single vertical pair reads far too low and makes open eyes look
    closed. ~0.3 open, <0.19 closed.
    """
    def ear(p1, p2, p3, p4, p5, p6):
        width = abs(landmarks[p4][0] - landmarks[p1][0]) or 1e-6
        v1 = abs(landmarks[p2][1] - landmarks[p6][1])
        v2 = abs(landmarks[p3][1] - landmarks[p5][1])
        return (v1 + v2) / (2.0 * width)

    # Left eye: corners 33/133, upper 160/158, lower 144/153.
    left = ear(33, 160, 158, 133, 153, 144)
    # Right eye: corners 362/263, upper 385/387, lower 380/373.
    right = ear(362, 385, 387, 263, 373, 380)
    return (left + right) / 2.0


def eye_center(landmarks) -> tuple[float, float]:
    """Centre of the visible eye (not the iris, which may be absent).

    Iris landmarks (468-477) only exist with an iris-enabled model; relying on
    them silently produced garbage and made every frame read as "looking away".
    The midpoint of the eye corners and lids always exists.
    """
    pts = (33, 133, 159, 145, 362, 263, 386, 374)
    xs = [landmarks[i][0] for i in pts]
    ys = [landmarks[i][1] for i in pts]
    return sum(xs) / len(xs), sum(ys) / len(ys)


def mouth_openness(landmarks) -> float:
    """Jaw opening as a fraction of face height (0 closed, ~0.3 wide open).

    Uses the inner-lip points (13 upper, 14 lower) relative to the face height.
    Speaking shows rapid variation in this value; the LLM judge looks at how
    often it changes across a window rather than a single value.
    """
    face_h = abs(landmarks[152][1] - landmarks[10][1]) or 1e-6
    gap = abs(landmarks[14][1] - landmarks[13][1])
    return float(min(1.0, gap / face_h))
