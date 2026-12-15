# Setup

## 1. Laptop (runs face analysis)

Requirements: Linux/macOS, `uv`, Python 3.12 (uv will fetch it).

```bash
cd laptop
./scripts/start.sh          # first run: creates .venv, fetches the ~4 MB model, serves
```

Then open <http://localhost:8000/>.

- Dashboard: `http://localhost:8000/`
- Phone simulator: `http://localhost:8000/phone` (uses the laptop webcam; no phone needed)
- Pairing QR: `http://localhost:8000/qr.png`

Firewall (Arch, `ufw`):

```bash
sudo ufw allow 8000/tcp
```

If you use the phone hotspot, make sure the laptop is on the hotspot network so
`ws://<hotspot-ip>:8000/ws` is reachable from the phone.

### Why MediaPipe is pinned

`mediapipe>=1.0` (LiteRT) segfaults on this machine on first inference. The
project pins `mediapipe==0.10.35` with `numpy<2` and
`opencv-python-headless<5`, which runs stably. Do not unpin without retesting.

## 2. Phone (Kotlin app)

Alibaba iQOO / any Android 8.0+ phone. Open `android/` in Android Studio and
run. See `android/README.md` for the manual steps (accessibility service for
blocking, DND access, starred contacts).

Fastest repeat installs: Android 11+ → Developer options → Wireless debugging
→ pair with Android Studio by QR.

## 3. First session

1. Hotspot on (phone), laptop connected.
2. Start the server; open the dashboard.
3. Phone: Scan QR on the dashboard → Connect.
4. Grant permissions on the setup screen. If one is greyed out:
   **App info → ⋮ → Allow restricted settings**.
5. Pick timer + mode + goals → Calibrate 30 s → Start.

## Troubleshooting

| Symptom | Fix |
| ------- | --- |
| Phone can't connect | Same network? Firewall open? Try `http://<ip>:8000/api/meta` on the phone browser |
| Keep Reconnecting | Fewer frames / smaller images; move closer to the laptop |
| Orb never leaves blue | Face must fill a good part of the frame; even light; recalibrate |
| Drowsy fires while reading | Raise light or look up slightly; `EYES_CLOSED_S` in `focus_rules.py` is the debounce |
| Blocking doesn't trigger | Accessibility service enabled? Blocked package list includes that app? |
