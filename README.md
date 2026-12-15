<div align="center">

# 🔵 FocusProof

### A timer tells you how long you sat there. FocusProof checks whether you were actually working.

**A phone app with an AI focus judge that can tell *thinking* from *drifting*.**
It never confuses looking down at a book with checking out, and it never mistakes muttering through a maths problem for chatting with a friend.

![Tests](https://img.shields.io/badge/tests-73%20passing-2ea44f)
![Android](https://img.shields.io/badge/Android-Kotlin%20%2B%20Compose-3DDC84)
![Python](https://img.shields.io/badge/laptop-FastAPI%20%2B%20MediaPipe-3776AB)
![LLM](https://img.shields.io/badge/AI%20judge-llama3.2%203B%2C%20100%25%20local-7C6CFF)
![Privacy](https://img.shields.io/badge/frames%20saved%20to%20disk-0-E5484D)

*iQOO Builders Cup prototype · repo `focus-forge_IQOO` · product name **FocusProof***

</div>

---

## ⚡ The 20-second version

| | |
|---|---|
| **Problem** | Study apps measure **time**, not **attention**. And the few that watch you get it wrong: they flag you for looking down at your book or looking away to think, which is *exactly what focused people do*. |
| **Idea** | Let cheap sensors gather **evidence**, and let a small **local AI judge** decide what that evidence *means*: `studying`, `thinking`, or `distracted`. |
| **Result** | One glowing **orb** on your phone. Blue while you work, amber when you start to slip, red when you've clearly drifted. A report at the end shows your *real* focus %. |
| **Why it's different** | It is designed to **not punish thinking.** Self-talk, chin-on-hand and staring at the ceiling while solving all stay blue. Every one of those cases has a unit test. |

---

## 🔮 The orb: the whole UI in one colour

| Orb | State | Means |
|:---:|---|---|
| 🔵 | `focused` | Studying or thinking. Keep going. |
| 🟠 | `drifting` | The judge saw one distracted window. A quiet heads-up, not a punishment. |
| 🔴 | `distracted` | Sustained distraction, or a clear fact (phone shaken for 4 s, eyes shut for 10 s). |
| 🟣 | `break` | You're on a break or a starred call. The clock pauses and nothing counts against you. |

---

## 🧪 Try to fool it

The best way to understand FocusProof is to see what it does when you misbehave, and when you only *look* like you're misbehaving. Every row is backed by a real test in `laptop/tests/`.

| You do this… | Orb | Who decides | Proven by |
|---|:---:|---|---|
| Read a book, eyes down | 🔵 | AI judge | `test_llm.py::test_studying_with_glances_stays_blue` |
| Stare at the ceiling to think | 🔵 | AI judge | `test_llm.py::test_thinking_stays_blue` |
| Mutter through a maths problem, hand on chin | 🔵 | AI judge | `test_self_talk.py::test_self_talk_while_solving_is_thinking` |
| Blink. A lot. | 🔵 | Rule | `test_focus_rules.py::test_blinking_never_fires_eyes_closed` |
| Close your eyes for a few seconds | 🔵 | Rule | `test_self_talk.py::test_brief_eyes_closed_is_thinking` |
| Shift in your chair / quick head shake | 🔵 | Rule | `test_instant.py::test_brief_shake_is_not_dancing` |
| Bump the phone briefly | 🔵 | Rule | `test_instant.py::test_brief_pickup_is_tolerated` |
| A friend sits down and you start chatting | 🟠→🔴 | AI judge | `test_self_talk.py::test_conversation_with_second_face_is_distracted` |
| Talk while gesturing out to the side | 🟠→🔴 | AI judge | `test_self_talk.py::test_talking_while_gesturing_out_is_distracted` |
| Stare blankly, eyes off work for 12 s+ | 🔴 + soft beep | AI judge | `test_self_talk.py::test_blank_staring_is_nudge` |
| Fall asleep (eyes shut 10 s+) | 🔴 + soft beep | Rule | `test_rule_split.py::test_eyes_rule_needs_10s` |
| Dance, sway or wave for 5 s | 🔴 "High motion" | Rule | `test_instant.py::test_dancing_goes_red_after_5s` |
| Pick up and play with your phone for 4 s | 🔴 | Rule | `test_rule_split.py::test_phone_shake_needs_4s` |
| The AI model crashes or replies with garbage | 🔵 stays calm | Safety net | `test_model_failure.py::test_judge_failure_does_not_turn_orb_red` |

> **Rule of thumb:** clear-cut physical facts are decided by **rules** in milliseconds. Anything that needs interpretation, such as *who* you're talking to or *why* you're looking away, goes to the **AI judge**.

---

## 🧠 How it works: a three-layer brain

```mermaid
flowchart LR
    subgraph PHONE["📱 Phone (Kotlin)"]
        CAM["Front camera<br/>480 px JPEG · 5 fps"]
        ACC["Accelerometer"]
        ORB(("🔵 Orb"))
    end

    subgraph LAPTOP["💻 Laptop (Python · FastAPI)"]
        MP["MediaPipe<br/>Face + Hands"]
        SIG["Per-frame signals<br/>head angle · eyes · mouth<br/>hands · face count · motion"]

        subgraph BRAIN["The three-layer brain"]
            L1["⚡ Layer 1: REFLEXES<br/>instant.py<br/>facts, no AI, ~instant"]
            L2["🤖 Layer 2: JUDGE<br/>llm_judge.py<br/>local LLM every 6 s"]
            L3["🧘 Layer 3: PATIENCE<br/>intent.py<br/>hysteresis"]
        end

        DASH["📊 Live dashboard<br/>+ report"]
    end

    CAM -- WebSocket --> MP --> SIG
    ACC -- pickup events --> L1
    SIG --> L1
    SIG --> L2 --> L3
    L1 --> DEC{{"_decide_state()<br/>one source of truth"}}
    L3 --> DEC
    DEC -- state JSON · 4×/s --> ORB
    DEC --> DASH
```

### ⚡ Layer 1: Reflexes (`laptop/focusproof/instant.py`)
Some things don't need an opinion. They are physical facts, so they skip the AI and turn the orb red right away:

| Fact | Must last | Reason shown |
|---|---|---|
| Phone shaken or picked up | **4 s** (brief knocks ignored) | `Phone picked up` |
| Head **or** hand moving hard (dancing, waving) | **5 s** | `High motion` |
| Eyes closed with a face visible | **10 s** (a blink never counts) | `Sleeping` |

### 🤖 Layer 2: The judge (`laptop/focusproof/llm_judge.py`)
Every 6 seconds the server summarises the window into **numbers only**, for example:

```
mode=book; face_present=98%; eyes_on_work=71%; max_faces=1; mouth_movement=9;
hand_near_face=34%; hand_extended=0%; longest_away=2s; phone_picked_up=False; ...
```

Two guards keep a small model honest:
1. **Rules suggest first.** `Window.hint()` computes a deterministic first guess (*"thinking: talking to self while working it out"*). The model then only has to confirm or correct it.
2. **The model can't wave away clear trouble.** If the hint says `distracted` (second person, blank staring, conversation), the model may agree or add nuance but cannot flip it to `studying`.

The model (`llama3.2:3b` via [Ollama](https://ollama.com)) was chosen after a head-to-head: it scored **7/7** on the studying/thinking/distracted cases, where `gemma2:2b` misread a brief face absence as distraction. It is pinned in memory (`keep_alive=30m`), so a verdict takes about 2 s on a laptop CPU and runs on a worker thread. Frames never wait for it.

It replies with strict JSON: `{"verdict": "thinking", "confidence": 0.8, "why": "solving aloud"}`. The `why` appears as one line under the orb, so you always know *why* the orb changed colour.

### 🧘 Layer 3: Patience (`laptop/focusproof/intent.py`)
A single glance should never turn the orb red.

```mermaid
stateDiagram-v2
    direction LR
    [*] --> Focused
    Focused --> Drifting: 1st "distracted" verdict
    Drifting --> Distracted: 2nd in a row
    Focused --> Distracted: strong cue (another person / talking) counts double
    Drifting --> Focused: calm verdict
    Distracted --> Focused: 1 calm verdict
    Focused --> Break: break or starred call
    Break --> Focused: resume
```

### 🛟 The safety net
If the AI is **slow, down, or talking nonsense**, FocusProof **never turns red or beeps on old rules alone.** It holds the last calm state until the judge speaks again. A broken model must never look like a distracted student. (`server.py::_decide_state`, tested in `test_model_failure.py`.)

---

## 🔒 Privacy by design

| Claim | How |
|---|---|
| **No video is ever saved** | The server keeps only the *latest* frame in memory for the live view. Nothing is written to disk. |
| **The AI never sees your face** | The LLM receives a line of numbers (percentages and counts), not pixels. |
| **Nothing leaves your network** | The LLM runs locally (`127.0.0.1:11434`). Phone and laptop talk over your own hotspot. |
| **App blocking can't read your screen** | The accessibility service has `canRetrieveWindowContent="false"`. It only knows *which app* is in front. |

---

## 📱 What the phone app does

**Before the session**
- **Scan a QR** on the laptop dashboard to pair. No typing IPs.
- Pick a **timer** (1 min demo, 5 min, 1.5 h), up to **two goals**, and a **work mode**: *Screen*, *Book* or *Writing*. Each mode allows a different eye angle (20° / 28° / 24°), because reading a book means looking further down than reading a screen.
- **Calibrate in 5 s**: "look at your work".

**During the session**
- 🔮 **Orb** with a one-line "why", plus an optional **self-view** with a red border when distracted.
- 🚫 **App blocking**: Instagram, TikTok and YouTube show a "This app is blocked" overlay.
- 🔕 **Quiet mode**: the ringer goes silent, but *media* stays on, so the calm music and the nudge still play. (Do Not Disturb muted those, so it was dropped.)
- 🎵 **Calming music** on tap, or offered automatically after repeated drift.
- 🔔 **Gentle nudge**: three soft beeps, at most once every 20 s, *only* for sleeping, blank staring or real distraction. **Never while you're thinking.**
- 💭 **Park a thought**: type "buy batteries" so it leaves your head, and see it again in the report.
- ☎️ **Starred-call pause**: the orb turns purple and the session pauses without penalty.
- ☕ **Break** button, which also pauses the clock.
- ✋ **Hold 5 s to cancel**: the only way to end early, so you can't quit on impulse.

**After the session**
- 📊 **Report**: real focus %, goals done, parked thoughts, a focused/drifting/distracted/break breakdown, and a replay timeline.
- 📈 **Drift pattern**: *"Focus usually drops around minute 31, a break now keeps it up."* (The prototype uses clearly **labelled sample history**; see `drift.py`.)

**Fair accounting:** focus % = focused time ÷ session time, **excluding** breaks, calls and Wi-Fi drops. A bad connection never counts against you.

---

## 🚀 Run it in 3 steps

**You need:** Linux or macOS (bash), [`uv`](https://docs.astral.sh/uv/), and optionally [Ollama](https://ollama.com) for the AI judge.

```bash
# 1. (optional but recommended) get the AI judge
ollama pull llama3.2:3b

# 2. start the laptop server: it creates the venv, downloads the face model and serves
cd laptop && ./scripts/start.sh

# 3. open the dashboard
open http://localhost:8000/
```

**No phone? No problem.** Open **<http://localhost:8000/phone>**. It is a browser phone simulator that uses your laptop webcam.

**With the phone:** install the APK (see [`docs/INSTALL_APK.md`](docs/INSTALL_APK.md)), put the laptop on the phone's hotspot, tap **Scan QR**, and go.

**Run the tests:**

```bash
cd laptop && uv run pytest        # 73 tests
```

| Setting | Default | What it does |
|---|---|---|
| `FOCUSPROOF_LLM` | `1` | `0` = rules-only mode, no AI |
| `FOCUSPROOF_LLM_MODEL` | `llama3.2:3b` | Any Ollama model |
| `FOCUSPROOF_LLM_INTERVAL` | `6` | Seconds between verdicts |
| `PORT` | `8000` | Server port (also baked into the QR) |
| `FOCUSPROOF_MODEL` | `laptop/models/face_landmarker.task` | MediaPipe face model path |

If Ollama isn't running, the server prints `model not found; rules fallback` and keeps working.

---

## 🗺️ Where everything lives

```
focus-forge_IQOO/
├── laptop/                          🐍 Python "brain" (FastAPI)
│   ├── focusproof/
│   │   ├── server.py                WebSocket, dashboard, _decide_state() ← start here
│   │   ├── vision.py                MediaPipe face (up to 3 faces) + hands → signals
│   │   ├── instant.py               ⚡ Layer 1: reflex rules (4 s / 5 s / 10 s)
│   │   ├── llm_judge.py             🤖 Layer 2: signal window, hint(), local LLM, JSON repair
│   │   ├── intent.py                🧘 Layer 3: hysteresis → orb state
│   │   ├── focus_rules.py           pure geometry + work modes (no MediaPipe/FastAPI imports → portable to Kotlin)
│   │   ├── session.py               timeline, focus %, report
│   │   ├── drift.py                 "focus usually drops at minute N" suggestion
│   │   └── static/                  dashboard, phone simulator, report page
│   └── tests/                       73 tests across 13 files
├── android/                         📱 Kotlin + Jetpack Compose app (v0.3.3, Android 8.0+)
│   └── app/src/main/java/com/focusproof/app/
│       ├── camera/CameraStreamer.kt     CameraX → 480 px JPEG @ 5 fps
│       ├── ws/FocusSocket.kt            WebSocket with reconnect + event queue
│       ├── focus/PickupDetector.kt      accelerometer pickup / shake
│       ├── blocking/AppBlockingService.kt  accessibility overlay
│       ├── dnd/SilentModeController.kt  ringer silent, media on
│       ├── call/StarredCallListener.kt  call → pause
│       ├── audio/                       synthesised calm pad + soft nudge
│       └── ui/                          Orb, screens, design system
└── docs/                            setup, demo script, AI deep-dive
```

---

## 🧑‍⚖️ Reviewer's quick tour (5 minutes)

If you only have five minutes, read these in order:

1. **`laptop/focusproof/server.py` → `_decide_state()`**: the single function that decides the orb colour for the phone, the dashboard and the timeline.
2. **`laptop/focusproof/llm_judge.py` → `SYSTEM_PROMPT` and `Window.hint()`**: the product rules, written as plain English and as code.
3. **`laptop/focusproof/instant.py`**: the three reflexes, about 120 lines.
4. **`laptop/focusproof/intent.py`**: why one glance never turns the orb red.
5. **`laptop/tests/test_self_talk.py`**: the "thinking vs distracted" cases, written as tests.

---

<details>
<summary><b>📡 Wire protocol (phone ⇄ laptop)</b></summary>

**Phone → laptop**
- Binary: JPEG frame, ~480 px wide, ~5 fps, quality 60
- `{"event": "frame_time", "ms": <epoch_ms>}` before each frame (for real latency on the dashboard)
- `{"type": "config", "mode": "screen"|"book"|"writing", "duration_s": 5400, "goals": ["…", "…"]}`
- `{"event": "start"|"pickup"|"call"|"call_end"|"break"|"break_end"|"cancel"|"end"}`
- `{"event": "goal_done", "goal": 0}` · `{"event": "thought", "text": "…"}` · `{"event": "music_answer", "accept": true}`

**Laptop → phone**
- `{"type": "hello", "ws_url": "…"}` on connect
- `{"type": "state", "state": "focused"|"drifting"|"distracted"|"break", "reason": "…", "focus_percent": 97.0, "time_left": …, "music_prompt": …, "nudge": true, "nudge_kind": "sleeping"|"blank"|"distracted", "judge": {"ok": true, "verdict": "thinking", "confidence": 0.8, "why": "…"}}` about 4×/s
- `{"type": "report", …}` after `end`

**HTTP:** `/` dashboard · `/phone` simulator · `/report` · `/qr.png` · `/api/state` · `/api/report` · `/api/drift` · `POST /api/drift/clock?minutes=27` (demo helper)

</details>

<details>
<summary><b>🔧 Engineering notes and fixes made on the way</b></summary>

- **Eyes:** the eye aspect ratio uses MediaPipe's standard 6-point formula. A 2-point version read too low and made open eyes look closed.
- **Gaze:** iris landmarks (468–477) don't exist unless the model includes them, and relying on them made every frame look like "looking away". Eye position now comes from eye corners and lids.
- **Hand to chin:** the detection box used to reach a full face-height below the chin, so a hand on a book counted as "thinking". It now covers only the chin and cheek.
- **No face ≠ eyes closed:** leaving the frame no longer inflates the sleeping timer (`test_no_face.py`).
- **JSON repair:** small models sometimes cut their reply off mid-string. `_extract_json` recovers truncated JSON (`test_json_parse.py`).
- **The judge never talks about eyes:** eye-closure data stays out of the prompt, so the "why" line doesn't say odd things like "eyes closed" while you're reading (`test_no_eye_why.py`).
- **MediaPipe pinned to 0.10.x:** 1.x segfaulted on first inference on the dev machine.

</details>

---

## 🧭 Honest limitations

- **The laptop does the vision work in this prototype.** On the **iQOO 16** the plan is to run it on the phone. `focus_rules.py` deliberately has no MediaPipe or FastAPI imports so it can be ported to Kotlin.
- **The judge sees numbers, not pixels.** That keeps it fast and private, but it can't tell "someone walked past" from "someone is talking to you" beyond face count and jaw movement.
- **A verdict arrives about every 8 s** (6 s window + ~2 s inference on CPU). The reflex layer covers the cases that need speed.
- **Starred calls:** modern Android hides the caller's number from third-party apps, so *any* incoming call triggers the pause. A *Simulate starred call* button exists for demos.
- **Drift history is labelled sample data** in this prototype. Real use would add each finished session.
- **Prototype traffic is unencrypted.** Use your own hotspot only.
- This is a focus aid, **not** a medical or productivity diagnosis.

---

## 📚 More docs

| Doc | For |
|---|---|
| [`docs/FOCUS_AI.md`](docs/FOCUS_AI.md) | Deep dive into the AI judge and the rules |
| [`docs/SETUP.md`](docs/SETUP.md) | Full setup and troubleshooting |
| [`docs/INSTALL_APK.md`](docs/INSTALL_APK.md) | Getting the app onto a phone |
| [`docs/DEMO.md`](docs/DEMO.md) | The 3-minute demo script |
| [`android/README.md`](android/README.md) | Android build, permissions, feature map |

<div align="center">

**🔵 Stay blue.**

</div>
