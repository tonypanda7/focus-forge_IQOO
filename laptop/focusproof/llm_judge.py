"""LLM focus judge (local, via Ollama).

The PRD's threshold rules treat "not looking at the camera" as distraction, but
*focused studying looks exactly like that*: reading a book, looking down, and
looking away to think are all normal. So the rules no longer decide the state on
their own; they produce cheap signals, and a small local LLM judges intent from
a rolling window of those signals.

Cadence is deliberately slow (one judgement every `interval_s`, default 10 s):
the judge only needs to answer "studying / thinking / distracted", and doing it
every few seconds would fight the frame loop for CPU on a laptop.

The judge can only *raise* a flag through the caller's hysteresis; a single
glance or a stretch of thinking is never "distracted".
"""

from __future__ import annotations

import json
import re
import time
import urllib.request
from dataclasses import dataclass, field

OLLAMA_URL = "http://127.0.0.1:11434/api/generate"
# Benchmarked against gemma2:2b on a laptop CPU: llama3.2:3b got 7/7 on the
# studying/thinking/distracted cases (gemma misread a brief face-absence as
# distraction). ~4 s per call leaves headroom under the 10 s cadence.
DEFAULT_MODEL = "llama3.2:3b"
ALLOWED_VERDICTS = {"studying", "thinking", "distracted"}

# What a window of observations looks like to the judge.
SYSTEM_PROMPT = """A student's focus monitor computed these measurements:
{signals}
A quick rule check suggests: {hint}
Rules: looking away, looking down, or glancing = normal studying. Talking or
having another person present = distracted. Staring with eyes off work for a
long time = distracted. Thinking (looking away but not blank) = thinking.

Confirm or correct the suggestion. Reply with ONLY JSON:
{"verdict":"studying|thinking|distracted","confidence":0.0-1.0,"why":"<=6 words"}"""


@dataclass
class Window:
    """Aggregated signals since the previous judgement."""

    seconds: float = 0.0
    frames: int = 0
    face_pct: float = 0.0  # % of frames with a face
    gaze_on_work_pct: float = 0.0  # % with eyes roughly on the calibrated work area
    head_turned_pct: float = 0.0
    eyes_closed_pct: float = 0.0
    max_faces: int = 1
    mouth_changes: int = 0  # jaw open/close transitions (speaking cue)
    longest_away_s: float = 0.0
    picked_up: bool = False
    mode: str = "screen"

    def as_prompt(self) -> str:
        return (
            f"mode={self.mode}; seconds={self.seconds:.0f}; frames={self.frames}; "
            f"face_present={self.face_pct:.0f}%; eyes_on_work={self.gaze_on_work_pct:.0f}%; "
            f"head_turned={self.head_turned_pct:.0f}%; eyes_closed={self.eyes_closed_pct:.0f}%; "
            f"max_faces={self.max_faces}; mouth_movement={self.mouth_changes}; "
            f"longest_away={self.longest_away_s:.0f}s; phone_picked_up={self.picked_up}"
        )

    def hint(self) -> str:
        """Deterministic first-pass verdict, so a weak model only has to agree.

        This encodes the product rules in code; the LLM's job is to catch
        ambiguity (e.g. "looking away" that is clearly thinking, not blank).
        """
        if self.max_faces >= 2 or self.mouth_changes >= 6:
            return "distracted (another person or talking detected)"
        if self.picked_up:
            return "distracted (phone picked up)"
        if self.longest_away_s >= 12 and self.gaze_on_work_pct < 20:
            return "distracted (blank staring for a long time)"
        if self.face_pct < 30:
            return "thinking (face not visible; briefly left desk)"
        if self.gaze_on_work_pct >= 25:
            return "studying (eyes mostly on the work area)"
        return "thinking (looking away but attentive; likely pondering)"


@dataclass
class Verdict:
    verdict: str = "studying"
    confidence: float = 0.0
    why: str = ""
    raw: str = ""
    at: float = 0.0
    ok: bool = False


def _extract_json(text: str) -> dict | None:
    """Models like to wrap JSON in prose; take the first balanced object."""
    start = text.find("{")
    while start != -1:
        depth = 0
        for i in range(start, len(text)):
            if text[i] == "{":
                depth += 1
            elif text[i] == "}":
                depth -= 1
                if depth == 0:
                    try:
                        return json.loads(text[start : i + 1])
                    except json.JSONDecodeError:
                        break
        start = text.find("{", start + 1)
    return None


class LlmJudge:
    def __init__(
        self,
        model: str = DEFAULT_MODEL,
        url: str = OLLAMA_URL,
        interval_s: float = 10.0,
        timeout_s: float = 15.0,
    ) -> None:
        self.model = model
        self.url = url
        self.interval_s = interval_s
        self.timeout_s = timeout_s
        # Rolling accumulation.
        self._frames = 0
        self._faces = 0
        self._gaze = 0
        self._turned = 0
        self._closed = 0
        self._max_faces = 1
        self._mouth_prev = 0.0
        self._mouth_changes = 0
        self._window_start = time.monotonic()
        self._last_face_at: float | None = None
        self._longest_away = 0.0
        self._picked_up = False
        self._mode = "screen"
        self.last: Verdict = Verdict()
        self.available = self._probe()

    # ------------------------------------------------------------------ input

    def feed(self, obs, t: float, gaze_on_work: bool, head_turned: bool) -> None:
        """Add one analysed frame to the current window."""
        self._frames += 1
        if obs.face:
            self._faces += 1
            self._last_face_at = t
        elif self._last_face_at is not None:
            self._longest_away = max(self._longest_away, t - self._last_face_at)
        if gaze_on_work:
            self._gaze += 1
        if head_turned:
            self._turned += 1
        if obs.face and obs.ear < 0.19:
            self._closed += 1
        self._max_faces = max(self._max_faces, getattr(obs, "faces", 1))
        # Count jaw open<->close transitions as a crude speaking cue.
        mouth = getattr(obs, "mouth_open", 0.0)
        if (mouth > 0.08) != (self._mouth_prev > 0.08):
            self._mouth_changes += 1
        self._mouth_prev = mouth
        if getattr(obs, "picked_up", False):
            self._picked_up = True

    def set_mode(self, mode: str) -> None:
        self._mode = mode

    # ----------------------------------------------------------------- output

    def window(self) -> Window:
        n = max(1, self._frames)
        return Window(
            seconds=time.monotonic() - self._window_start,
            frames=self._frames,
            face_pct=100.0 * self._faces / n,
            gaze_on_work_pct=100.0 * self._gaze / n,
            head_turned_pct=100.0 * self._turned / n,
            eyes_closed_pct=100.0 * self._closed / n,
            max_faces=self._max_faces,
            mouth_changes=self._mouth_changes,
            longest_away_s=self._longest_away,
            picked_up=self._picked_up,
            mode=self._mode,
        )

    def due(self) -> bool:
        return (time.monotonic() - self._window_start) >= self.interval_s and self._frames > 0

    def judge(self) -> Verdict:
        """Classify the window, then reset it."""
        win = self.window()
        self._reset()
        if not self.available:
            return Verdict(ok=False, raw="ollama unavailable")

        prompt = SYSTEM_PROMPT.replace("{signals}", win.as_prompt()).replace("{hint}", win.hint())
        body = json.dumps(
            {
                "model": self.model,
                "prompt": prompt,
                "stream": False,
                "options": {"temperature": 0.0, "num_predict": 48, "num_ctx": 1024},
            }
        ).encode()
        req = urllib.request.Request(self.url, data=body, headers={"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=self.timeout_s) as resp:
                text = json.loads(resp.read()).get("response", "")
        except Exception as exc:  # timeouts, ollama not running, model missing
            self.last = Verdict(ok=False, raw=f"error: {exc}", at=time.monotonic())
            return self.last

        data = _extract_json(text)
        if not data or data.get("verdict") not in ALLOWED_VERDICTS:
            self.last = Verdict(ok=False, raw=text.strip()[:120], at=time.monotonic())
            return self.last

        try:
            conf = float(data.get("confidence", 0.5))
        except (TypeError, ValueError):
            conf = 0.5

        verdict = data["verdict"]
        # Safety: strong deterministic evidence (a second person, talking,
        # phone pickup, prolonged blank staring) must not be talked down to
        # "studying" by a weak model. The LLM may only agree or add nuance.
        hint = win.hint()
        if hint.startswith("distracted") and verdict != "distracted":
            verdict = "distracted"
            conf = max(conf, 0.6)

        self.last = Verdict(
            verdict=verdict,
            confidence=max(0.0, min(1.0, conf)),
            why=str(data.get("why", ""))[:60],
            raw=text.strip()[:200],
            at=time.monotonic(),
            ok=True,
        )
        return self.last

    def _reset(self) -> None:
        self._frames = 0
        self._faces = 0
        self._gaze = 0
        self._turned = 0
        self._closed = 0
        self._max_faces = 1
        self._mouth_changes = 0
        self._longest_away = 0.0
        self._picked_up = False
        self._window_start = time.monotonic()

    def _probe(self) -> bool:
        """True if Ollama is reachable and the model is present."""
        try:
            with urllib.request.urlopen("http://127.0.0.1:11434/api/tags", timeout=2) as r:
                tags = json.loads(r.read()).get("models", [])
            names = {m.get("name", "") for m in tags}
            return any(n == self.model or n.startswith(self.model.split(":")[0]) for n in names)
        except Exception:
            return False
