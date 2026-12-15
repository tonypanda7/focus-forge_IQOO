# FocusProof

Help people stay focused on any task, studying or work, without drifting into
scrolling. Phone app + laptop analysis. iQOO Builders Cup prototype.

## What is here

| Folder    | Part                                                              |
| --------- | ----------------------------------------------------------------- |
| `laptop/` | Python server: FastAPI, MediaPipe Face Landmarker, focus rules, live dashboard |
| `android/`| Kotlin phone app: CameraX streaming, orb, goals, blocking, DND    |

The laptop is the prototype "server". The phone sends frames and events and
draws the result. In this prototype the laptop runs face analysis; on the
iQOO 16 we plan to run it on the phone. `focus_rules.py` is pure and has no
MediaPipe or FastAPI imports, so it can be ported to Kotlin.

## Quick start (laptop)

```bash
cd laptop
./scripts/start.sh          # creates venv, fetches the model, runs the server
```

Open <http://localhost:8000/> for the dashboard and the pairing QR code.
Run the tests with `uv run pytest`.

No camera or phone? Open <http://localhost:8000/phone> to drive a simulator.

## Settings

| Env var            | Default | Meaning                                      |
| ------------------ | ------- | -------------------------------------------- |
| `PORT`             | `8000`  | Server port, used in the QR/WS URL           |
| `FOCUSPROOF_MODEL` | `laptop/models/face_landmarker.task` | Model path |

## Protocol (PRD section 2)

Phone → laptop:

- binary frame: a 480 px JPEG, ~5 per second
- `{"event": "frame_time", "ms": <epoch_ms>}` sent right before a frame, so the dashboard can show real delay
- `{"event": "pickup" | "call" | "call_end" | "break" | "break_end" | "goal_done" | "thought" | "music_answer" | "cancel" | "end" | ...}`
- `{"type": "config", "mode": "screen"|"book"|"writing", "duration_s": 5400, "goals": ["...", "..."]}`

Laptop → phone:

- `{"type": "state", "state": "focused"|"drifting"|"distracted"|"break", "reason": "...", "focus_percent": 97.0, "eye_points": [[x,y],...]}`

## Focus rules (PRD section 5)

| Signal                            | Condition | Label          |
| --------------------------------- | --------- | -------------- |
| No face                           | 5 s       | Away from desk |
| Head turned > 30°                 | 5 s       | Looking away   |
| Eyes off work area (per mode)     | 5 s       | Looking away   |
| Eyes closed                       | 3 s       | Drowsy         |
| Accelerometer (phone)             | immediate | Phone picked up|

Return to blue after 2 s of normal behaviour. Focus % = focused time / session
time, excluding breaks, calls and link drops.
