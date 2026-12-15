# Demo run sheet

Matches PRD section 8. One operator on the laptop, one on the phone (you).

## Before recording

1. Phone: turn on hotspot; laptop connects to it.
2. Laptop: `cd laptop && ./scripts/start.sh` — dashboard opens at
   `http://localhost:8000/`, QR in the bottom-right card.
3. Check the firewall allows port 8000 on the hotspot interface, and the
   printed `ws://<hotspot-ip>:8000/ws` is reachable from the phone.
4. Phone: open FocusProof → Scan QR → grant Camera / Activity / Notification.
5. If blocking is used: Settings → Accessibility → FocusProof → On.
   Settings → Notifications → Do Not Disturb access → FocusProof → allow.
6. Recording: phone screen recorder, laptop screen recorder, and the wide
   shot camera. **Clap once** at the start.
7. Set the laptop drift clock to 27 minutes so the suggestion can be shown:
   `curl -X POST "http://localhost:8000/api/drift/clock?minutes=27"`.

## Take (≈3 minutes)

| # | Do this on the phone | What to say / show on laptop |
| - | -------------------- | ---------------------------- |
| 1 | Timer = **5 min (short demo)**, goals: *Read chapter 4*, *Draft outline*; mode **Screen** | Configure, then Continue |
| 2 | Calibrate: look at your work for 5 s | Dashboard shows the phone's webcam with markers |
| 3 | Try to open a **blocked app** (Instagram / YouTube) | Orb stays blue; the block overlay appears |
| 4 | Read normally for ~10 s | Orb stays **deep blue**, `focused`, head angle steady |
| 5 | Turn your head away, then move your eyes off | Dashboard reacts: label flips to **Looking away**, orb turns **amber → red** |
| 6 | Close your eyes for 3 s | Label **Drowsy** |
| 7 | Keep drifting until the **music prompt** appears; tap **Yes** | Orb red before the prompt |
| 8 | Receive a **call from a starred contact** (or use *Simulate starred call*) | Orb turns **purple**, reason *Call from starred contact*, session paused |
| 9 | **Park a thought** ("buy batteries") | Appears in Parked thoughts on the dashboard |
| 10 | Show the **drift suggestion** (dashboard "Drift pattern") if not already visible | "Focus usually drops around minute 31…" |
| 11 | **Hold Cancel for 5 s** → report | Report shows focus %, goals, replay timeline; timeline logs *ended early*; there is only one end control (hold) |

## Say this in the video

> "In this prototype the laptop runs face analysis. On the iQOO 16 we plan to
> run it on the phone."

## If a feature fails on the day

- The PRD says the laptop is the prototype server, the phone runs the session,
  camera, blocking and sensors. Show those four if analysis glitches.
- Delay/drops: fewer frames or smaller images (the Android side exposes a
  frame-size constant; the laptop accepts any size).
- Gaze is inaccurate: head pose carries the demo; keep light even.
