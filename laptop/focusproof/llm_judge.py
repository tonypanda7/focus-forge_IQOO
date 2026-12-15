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

# Keep the model resident so every judgement is the warm ~2 s, not a 10 s
# reload. Ollama unloads unused models; this pins it for the session.
KEEP_ALIVE = "30m"

# A blink lasts ~0.1-0.4 s; only count closure lasting longer than this.
CLOSED_DEBOUNCE_S = 0.5
# "Eyes closed for a long time" (checked out / drowsy), not a blink or a blink-run.
EYES_CLOSED_LONG_S = 10.0
ALLOWED_VERDICTS = {"studying", "thinking", "distracted"}

# What a window of observations looks like to the judge.
SYSTEM_PROMPT = """A student's focus monitor computed these measurements:
{signals}
A quick rule check suggests: {hint}

KEY RULES:
- Reading a book/screen, looking down, or glancing around = normal studying.
- Talking to yourself while solving (mouth moving, hand to chin, eyes on work,
  gesturing at your own page) = THINKING, not distraction.
- Talking WITH someone (a second face, or gesturing out toward a person) =
  DISTRACTED.
- Looking away, or a hand on the chin = THINKING.
- Staring blankly with eyes off work for a long time = DISTRACTED (checked out).
- Lots of head/body movement (dancing, swaying, singing with movement, shaking,
  nodding hard, fidgeting a lot) = DISTRACTED. Studying is mostly still.

Confirm or correct the suggestion.

Reply with a JSON object that has exactly three keys:
- "verdict": ONE word, either studying or thinking or distracted
- "confidence": a number from 0 to 1
- "why": at most 6 words, naming the MAIN signal only. Do not mention the eyes.

Pick ONE word for verdict. Do not write the options list into the answer.
You MUST reply in English."""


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
    # Hand / gesture cues:
    hand_near_face_pct: float = 0.0  # chin/cheek resting: thinking
    hand_near_work_pct: float = 0.0  # hand on the page/desk: engaged
    hand_extended_pct: float = 0.0  # hand out to the side: maybe gesturing
    hand_movement_avg: float = 0.0  # 0..1
    # Speech pattern:
    mouth_active_pct: float = 0.0  # % of frames with the jaw open
    longest_eyes_closed_s: float = 0.0
    head_motion_avg: float = 0.0  # 0..1, face movement per frame
    head_motion_high_pct: float = 0.0  # % of frames with strong motion
    largest_face_move: float = 0.0  # biggest single-frame jump, 0..1

    def as_prompt(self) -> str:
        return (
            f"mode={self.mode}; seconds={self.seconds:.0f}; frames={self.frames}; "
            f"face_present={self.face_pct:.0f}%; eyes_on_work={self.gaze_on_work_pct:.0f}%; "
            f"head_turned={self.head_turned_pct:.0f}%; "
            f"max_faces={self.max_faces}; mouth_movement={self.mouth_changes}; "
            f"mouth_open={self.mouth_active_pct:.0f}%; "
            f"hand_near_face={self.hand_near_face_pct:.0f}%; "
            f"hand_on_work={self.hand_near_work_pct:.0f}%; "
            f"hand_extended={self.hand_extended_pct:.0f}%; hand_motion={self.hand_movement_avg:.2f}; "
            f"longest_away={self.longest_away_s:.0f}s; phone_picked_up={self.picked_up}; "
            f"head_motion={self.head_motion_avg:.2f} (high_motion={self.head_motion_high_pct:.0f}% "
            f"of frames, biggest_jump={self.largest_face_move:.2f})"
        )

    def hint(self) -> str:
        """Deterministic first-pass verdict, so a weak model only has to agree.

        Encodes the product rules in code; the LLM's job is to catch ambiguity
        (self-talk vs conversation, thinking vs blank staring).
        """
        # Another person, or talking while gesturing out to the side.
        if self.max_faces >= 2:
            return "distracted (another person is in view)"
        # Dancing, swaying, singing with movement, shaking or nodding hard:
        # lots of *sustained* face movement is not studying. A short shake must
        # not trip this, so require most of the window to be moving, not a bit.
        if self.head_motion_high_pct >= 70:
            return "distracted (moving around a lot; dancing/moving)"
        if self.head_motion_avg >= 0.7 and self.head_motion_high_pct >= 50 and self.gaze_on_work_pct < 50:
            return "distracted (moving around a lot; dancing/moving)"
        talking = self.mouth_changes >= 6 or self.mouth_active_pct >= 40
        if talking and self.hand_extended_pct >= 25:
            return "distracted (talking and gesturing toward someone)"
        # Eyes closed for a long time is drowsy/checked out, not thinking.
        if self.longest_eyes_closed_s >= EYES_CLOSED_LONG_S:
            return "sleeping (eyes closed over 10s)"
        if self.picked_up:
            return "distracted (phone picked up)"
        if self.longest_away_s >= 12 and self.gaze_on_work_pct < 20:
            return "distracted (blank staring for a long time)"
        # Talking: self-talk is accompanied by engagement with the work (eyes
        # on it, or a hand on the page/chin). Talking with no work evidence for
        # a whole window is more likely a conversation, so it counts as
        # distraction; the AI still makes the final call.
        if talking:
            engaged = (
                self.gaze_on_work_pct >= 15
                or self.hand_near_face_pct >= 10
                or self.hand_near_work_pct >= 10
            )
            if engaged:
                return "thinking (talking to self while working it out)"
            if self.mouth_active_pct >= 45 or self.mouth_changes >= 8:
                return "distracted (talking, not looking at the work)"
            return "thinking (talking quietly; likely self-talk)"
        if self.face_pct < 30:
            return "thinking (face not visible; briefly left desk)"
        if self.hand_near_face_pct >= 20:
            return "thinking (hand to chin; pondering)"
        if self.gaze_on_work_pct >= 25:
            return "studying (eyes mostly on the work area)"
        return "thinking (looking away but attentive; likely pondering)"

    def nudge(self) -> str | None:
        """Which gentle beep nudge (if any) this window calls for."""
        if self.longest_eyes_closed_s >= EYES_CLOSED_LONG_S:
            return "sleeping"
        if self.longest_away_s >= 12 and self.gaze_on_work_pct < 20:
            return "blank"
        return None


@dataclass
class Verdict:
    verdict: str = "studying"
    confidence: float = 0.0
    why: str = ""
    raw: str = ""
    at: float = 0.0
    ok: bool = False


def _extract_json(text: str) -> dict | None:
    """Models like to wrap JSON in prose; take the first balanced object.

    Also tolerates a reply truncated mid-string (small `num_predict`): we close
    the open quote/braces so a nearly-complete answer is not thrown away, and
    fall back to a regex for the key fields.
    """
    start = text.find("{")
    while start != -1:
        depth = 0
        in_str = False
        esc = False
        for i in range(start, len(text)):
            c = text[i]
            if in_str:
                if esc:
                    esc = False
                elif c == "\\":
                    esc = True
                elif c == '"':
                    in_str = False
                continue
            if c == '"':
                in_str = True
            elif c == "{":
                depth += 1
            elif c == "}":
                depth -= 1
                if depth == 0:
                    try:
                        return json.loads(text[start : i + 1])
                    except json.JSONDecodeError:
                        break
        # Truncated: close the string and braces and try again.
        candidate = text[start:]
        if in_str:
            candidate += '"'
        candidate += "}" * max(1, depth)
        try:
            return json.loads(candidate)
        except json.JSONDecodeError:
            pass
        start = text.find("{", start + 1)

    # Last resort: pull the fields we need with regex from a chopped reply.
    verdict = re.search(r'"verdict"\s*:\s*"(studying|thinking|distracted)"', text)
    if verdict:
        conf = re.search(r'"confidence"\s*:\s*([0-9.]+)', text)
        why = re.search(r'"why"\s*:\s*"([^"]*)"?', text)
        return {
            "verdict": verdict.group(1),
            "confidence": conf.group(1) if conf else "0.5",
            "why": why.group(1) if why else "",
        }
    return None


class LlmJudge:
    def __init__(
        self,
        model: str = DEFAULT_MODEL,
        url: str = OLLAMA_URL,
        interval_s: float = 10.0,
        timeout_s: float = 45.0,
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
        self._mouth_open_frames = 0
        self._window_start = time.monotonic()
        self._last_face_at: float | None = None
        self._longest_away = 0.0
        self._picked_up = False
        self._mode = "screen"
        self._closed_started: float | None = None
        self._longest_closed = 0.0
        self._current_closed = 0.0
        self._hand_face = 0
        self._hand_work = 0
        self._hand_ext = 0
        self._hand_motion_sum = 0.0
        self._head_motion_sum = 0.0
        self._head_motion_high = 0
        self._head_motion_max = 0.0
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
            # Blink filter: a blink lasts ~0.1-0.4 s. Only treat closure as
            # real once it has lasted CLOSED_DEBOUNCE_S, so blinks never count.
            if self._closed_started is None:
                self._closed_started = t
            # Track continuous closure across windows (not capped by window size).
            self._current_closed = t - self._closed_started
            if self._current_closed >= CLOSED_DEBOUNCE_S:
                self._closed += 1
                self._longest_closed = max(self._longest_closed, self._current_closed)
        elif obs.face:
            # Face visible and eyes open: the closure has genuinely ended.
            self._closed_started = None
            self._current_closed = 0.0
        else:
            # No face at all: we cannot know the eyes are closed, so stop the
            # closure timer. Otherwise an empty frame inflated it for minutes.
            self._closed_started = None
            self._current_closed = 0.0
        self._max_faces = max(self._max_faces, getattr(obs, "faces", 1))
        # Jaw open<->close transitions and total open time are the speaking cue.
        mouth = getattr(obs, "mouth_open", 0.0)
        if mouth > 0.08:
            self._mouth_open_frames += 1
        if (mouth > 0.08) != (self._mouth_prev > 0.08):
            self._mouth_changes += 1
        self._mouth_prev = mouth
        # Hand / gesture cues.
        if getattr(obs, "hand_near_face", False):
            self._hand_face += 1
        if getattr(obs, "hand_near_work", False):
            self._hand_work += 1
        if getattr(obs, "hand_extended", False):
            self._hand_ext += 1
        self._hand_motion_sum += float(getattr(obs, "hand_movement", 0.0) or 0.0)
        motion = float(getattr(obs, "head_motion", 0.0) or 0.0)
        self._head_motion_sum += motion
        self._head_motion_max = max(self._head_motion_max, motion)
        if motion >= 0.5:
            self._head_motion_high += 1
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
            hand_near_face_pct=100.0 * self._hand_face / n,
            hand_near_work_pct=100.0 * self._hand_work / n,
            hand_extended_pct=100.0 * self._hand_ext / n,
            hand_movement_avg=self._hand_motion_sum / n,
            mouth_active_pct=100.0 * self._mouth_open_frames / n,
            longest_eyes_closed_s=max(self._longest_closed, self._current_closed),
            head_motion_avg=self._head_motion_sum / n,
            head_motion_high_pct=100.0 * self._head_motion_high / n,
            largest_face_move=self._head_motion_max,
        )

    def due(self) -> bool:
        return (time.monotonic() - self._window_start) >= self.interval_s and self._frames > 0

    def judge(self) -> Verdict:
        """Classify the window, then start a fresh one.

        The window is reset *after* inference: resetting first would throw away
        the seconds spent thinking, adding ~2-3 s to every cycle.
        """
        win = self.window()
        if not self.available:
            self._reset()
            return Verdict(ok=False, raw="ollama unavailable")

        prompt = SYSTEM_PROMPT.replace("{signals}", win.as_prompt()).replace("{hint}", win.hint())
        body = json.dumps(
            {
                "model": self.model,
                "prompt": prompt,
                "stream": False,
                "keep_alive": KEEP_ALIVE,
                "options": {"temperature": 0.0, "num_predict": 32, "num_ctx": 1024},
            }
        ).encode()
        req = urllib.request.Request(self.url, data=body, headers={"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=self.timeout_s) as resp:
                text = json.loads(resp.read()).get("response", "")
        except Exception as exc:  # timeouts, ollama not running, model missing
            self.last = Verdict(ok=False, raw=f"error: {exc}", at=time.monotonic())
            self._reset()
            return self.last

        data = _extract_json(text)
        if not data or data.get("verdict") not in ALLOWED_VERDICTS:
            self.last = Verdict(ok=False, raw=text.strip()[:120], at=time.monotonic())
            self._reset()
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
        self._reset()
        return self.last

    def _reset(self) -> None:
        self._frames = 0
        self._faces = 0
        self._gaze = 0
        self._turned = 0
        self._closed = 0
        self._max_faces = 1
        self._mouth_changes = 0
        self._mouth_open_frames = 0
        self._longest_away = 0.0
        self._picked_up = False
        # Do NOT reset _closed_started / _current_closed: closing the eyes is a
        # continuous physical state. Resetting it every window would cap the
        # measurable duration at the window size and miss a 30 s closure.
        self._longest_closed = 0.0  # peak within the *next* window only
        self._hand_face = 0
        self._hand_work = 0
        self._hand_ext = 0
        self._hand_motion_sum = 0.0
        self._head_motion_sum = 0.0
        self._head_motion_high = 0
        self._head_motion_max = 0.0
        self._window_start = time.monotonic()

    def warm(self) -> None:
        """Load the model and prime its prompt cache with the real prompt.

        The first couple of calls with a large system prompt take ~8-11 s while
        Ollama processes and caches it; after that they drop to ~2 s. Warming
        with the actual prompt (not a dummy string) makes the first verdict fast.
        """
        sample = Window(frames=30, seconds=6, face_pct=95, gaze_on_work_pct=50, max_faces=1)
        prompt = SYSTEM_PROMPT.replace("{signals}", sample.as_prompt()).replace("{hint}", sample.hint())
        for _ in range(2):  # two passes: first fills the cache, second confirms it
            body = json.dumps(
                {
                    "model": self.model,
                    "prompt": prompt,
                    "stream": False,
                    "keep_alive": KEEP_ALIVE,
                    "options": {"num_predict": 32, "num_ctx": 1024},
                }
            ).encode()
            req = urllib.request.Request(self.url, data=body, headers={"Content-Type": "application/json"})
            try:
                with urllib.request.urlopen(req, timeout=120) as r:
                    r.read()
            except Exception:
                return

    def _probe(self) -> bool:
        """True if Ollama is reachable and the model is present."""
        try:
            with urllib.request.urlopen("http://127.0.0.1:11434/api/tags", timeout=2) as r:
                tags = json.loads(r.read()).get("models", [])
            names = {m.get("name", "") for m in tags}
            return any(n == self.model or n.startswith(self.model.split(":")[0]) for n in names)
        except Exception:
            return False
