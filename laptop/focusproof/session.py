"""Session state shared by the WebSocket handler and the dashboard.

Holds the latest frame, the analyser output, the focus engine and an append-only
event log that backs the replay timeline (F8).
"""

from __future__ import annotations

import itertools
import time
from dataclasses import dataclass, field

from .focus_rules import EngineConfig, FocusEngine, State, WorkMode


@dataclass
class SessionConfig:
    duration_s: int = 90 * 60
    goals: list[str] = field(default_factory=lambda: ["Read chapter 4", "Draft outline"])
    mode: WorkMode = field(default_factory=WorkMode.screen)
    blocked_apps: list[str] = field(default_factory=list)
    starred_contacts: list[str] = field(default_factory=list)


@dataclass
class FrameView:
    jpeg: bytes = b""
    width: int = 0
    height: int = 0
    eye_points: list[list[float]] = field(default_factory=list)
    face_points: list[list[float]] = field(default_factory=list)
    frame_id: int = 0
    recv_t: float = 0.0
    process_ms: float = 0.0
    head_angle: tuple[float, float, float] = (0.0, 0.0, 0.0)
    eye_state: str = "open"


@dataclass
class Thought:
    t: float
    text: str
    id: int = field(default_factory=lambda: next(_ids))


@dataclass
class Session:
    cfg: SessionConfig = field(default_factory=SessionConfig)
    engine: FocusEngine = field(default_factory=FocusEngine)
    started_at: float | None = None  # wall clock
    t0: float = 0.0  # monotonic session origin
    view: FrameView = field(default_factory=FrameView)
    timeline: list[dict] = field(default_factory=list)  # {t, state, label, reason}
    events: list[dict] = field(default_factory=list)  # event log rows
    thoughts: list[Thought] = field(default_factory=list)
    goals_done: list[bool] = field(default_factory=lambda: [False, False])
    focus_streak: int = 0
    connected: bool = False
    last_frame_at: float = 0.0
    cancelled: bool = False
    music_offered: bool = False
    fps_window: list[float] = field(default_factory=list)
    latency_ms: float = 0.0
    pending_capture_ms: float | None = None
    # LLM judge ownership (None when disabled).
    judge: object | None = None
    intent: object | None = None
    judge_busy: bool = False
    last_verdict: dict = field(default_factory=dict)
    nudge: bool = False
    nudge_kind: str = ""
    nudge_at: float = 0.0
    # Fast-path overrides (second person, pickup, motion) that bypass the LLM.
    instant: object | None = None
    last_pickup_at: float = -1.0

    def elapsed(self, now: float | None = None) -> float:
        if self.started_at is None:
            return 0.0
        now = time.monotonic() if now is None else now
        return max(0.0, now - self.t0)

    def time_left(self, now: float | None = None) -> int:
        return max(0, int(self.cfg.duration_s - self.elapsed(now)))

    def log(self, t: float, kind: str, text: str) -> None:
        self.events.append({"t": round(t, 1), "kind": kind, "text": text})

    def fps(self) -> float:
        if len(self.fps_window) < 2:
            return 0.0
        span = self.fps_window[-1] - self.fps_window[0]
        return round((len(self.fps_window) - 1) / span, 1) if span > 0 else 0.0

    def focus_percent_from_timeline(self) -> float:
        """Focus % from what was actually shown, judged by the LLM when active.

        `focused` counts as focused; `drifting`, `distracted` and `break` do
        not. Falls back to the rule engine before any timeline exists.
        """
        if not self.timeline:
            return round(self.engine.focus_percent, 1)
        focused = sum(1 for row in self.timeline if row.get("state") == "focused")
        return round(100.0 * focused / len(self.timeline), 1)

    def report(self) -> dict:
        counts: dict[str, int] = {}
        for row in self.timeline:
            counts[row["state"]] = counts.get(row["state"], 0) + 1
        total = sum(counts.values()) or 1
        return {
            "type": "report",
            "focus_percent": self.focus_percent_from_timeline(),
            "duration_s": round(self.elapsed(), 1),
            "goals_done": sum(1 for g in self.goals_done if g),
            "goals_total": len(self.goals_done),
            "breakdown": {k: round(100 * v / total, 1) for k, v in counts.items()},
            "timeline": self.timeline,
            "events": self.events,
            "thoughts": [{"t": th.t, "text": th.text} for th in self.thoughts],
            "ended_early": self.cancelled,
        }


_ids = itertools.count(1)


def new_session(now: float | None = None) -> Session:
    s = Session()
    s.t0 = time.monotonic() if now is None else now
    s.started_at = time.time()
    s.engine.start(0.0)
    return s


def start_session(cfg: SessionConfig | None = None) -> Session:
    s = new_session()
    if cfg is not None:
        s.cfg = cfg
        s.goals_done = [False] * len(cfg.goals)
        s.engine = FocusEngine(EngineConfig(work_mode=cfg.mode))
        s.engine.start(0.0)
    s.log(0.0, "session", "Session started")
    return s


def empty_view() -> FrameView:
    return FrameView()


def state_name(state: State | str) -> str:
    return state.value if isinstance(state, State) else str(state)
