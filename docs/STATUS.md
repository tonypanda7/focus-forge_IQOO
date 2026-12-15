# Build status

Tracked against the PRD build order (section 9). Dates are the PRD's.

## Laptop (done)

| Area | Status | Where |
| ---- | ------ | ----- |
| Camera stream + dashboard with face/eye markers | done | `laptop/focusproof/` |
| Focus rules (no face, head, eyes, drowsy, pickup; return-to-blue; focus %) | done, unit-tested | `focus_rules.py` |
| Work modes (Screen / Book / Writing) | done | `focus_rules.py` |
| Orb state machine (focused / drifting / distracted / break) | done | `focus_rules.py` |
| Session log + replay timeline + report | done | `session.py`, `/report` |
| Thought parking, goals, call pause, cancel, music prompt | done (server side) | `server.py` |
| QR pairing | done | `/qr.png` |
| Drift-pattern suggestion (F14) with labelled sample history | done | `drift.py` |
| Reconnecting stops the focus clock | done | `server.py` |
| Phone simulator (no phone needed) | done | `/phone` |
| One-command start | done | `scripts/start.sh` |
| Tests | 14 passing | `tests/` |

## Phone (Android, in progress)

See `android/README.md` when present. Features map to the PRD F1–F13.

## Next (by PRD date)

- 16 Dec: phone streams frames, dashboard shows them — **laptop half done**, verify with phone.
- 17 Dec: rules, modes, orb end to end — **done** on laptop; confirm on phone.
- 18 Dec: blocking, DND, calls, cancel — Android side.
- 19 Dec: self-view, music, thought parking, timeline, drift — laptop done; Android side.
- 20 Dec: freeze, test, record (`docs/DEMO.md`).

## Known constraints

- No Android SDK/JDK here: the APK is built in Android Studio (or on another machine).
- MediaPipe pinned to 0.10.35 (1.x segfaults on this machine).
- Prototype traffic is unencrypted: own hotspot only (PRD section 3).
