# FocusProof Android

Kotlin / Jetpack Compose phone client for the FocusProof hackathon prototype.
The phone streams front-camera frames and events to the laptop (FastAPI + MediaPipe),
draws a coloured "focus orb" from the laptop's state, and runs the focus features
(app blocking, DND, thought parking, starred-call pause, calming music).

- Package: `com.focusproof.app`
- Version **0.2.0** — must be reinstalled on the phone (uninstalling is not
  needed; `adb install -r` or Android Studio Run will upgrade in place)
- minSdk 26 · compileSdk/targetSdk 35 (compiles against the installed SDK 36)
- Kotlin 2.2.20 (+ `org.jetbrains.kotlin.plugin.compose`) · AGP 8.13.2 · Gradle 8.13
- Compose BOM 2025.12.01 · CameraX 1.7.0 · OkHttp 4.12.0 · ML Kit barcode-scanning 17.3.0

### What's new in 0.2.0

- **Sound nudge**: when the laptop's state has `nudge: true` (and optional
  `nudge_kind`), the phone plays a soft triple beep (~0.15 s tones, ~30 % media
  volume, not an alarm). It fires on the false→true edge and at most once per
  20 s; silent while on break/on a call and when the **Sound nudge** chip
  (⋮ menu on the Session screen) is off. The toggle is remembered.
- **Calming music** button on the Session screen: starts/stops a soft looping
  ambient pad immediately (label switches to **Stop music** with a playing
  animation). The automatic "(music prompt) Yes" starts the *same* player, so
  the two never overlap; it stops at session end/cancel.
- **Judge "why" line** under the orb (one line, e.g. "thinking · solving
  aloud") when the laptop sends a `judge` object.
- The APK is also copied to `dist/FocusProof-debug.apk` at the repo root.

Both sounds use the **media stream**: make sure the phone's media volume is up
(~30–50 % is plenty) and the ringer is not on silent-only if you expect audio.

Build on a machine with the SDK installed:

```bash
cd android
JAVA_HOME=$HOME/Android/jdk17 ANDROID_HOME=$HOME/Android/sdk ./gradlew :app:assembleDebug
# -> app/build/outputs/apk/debug/app-debug.apk
```

---

## 1. Build

Requirements: **Android Studio** (Ladybug / Meerkat or newer) with JDK 17 and
Android SDK Platform 35 (36 also works). The project is verified to build with
the command below before each demo (last verified: 0.2.0, BUILD SUCCESSFUL).

1. *File → Open…* → select this `android/` folder.
2. Studio creates the Gradle wrapper from `gradle/wrapper/gradle-wrapper.properties`
   (Gradle 8.13) on the first sync — `gradlew` is intentionally not committed.
3. Wait for the SDK downloads, then **Run ▶** on a physical phone
   (Android 8.0+; the iQOO 16 is the final target).
4. If Studio asks about `local.properties`, let it create it.

Command line (after the first Studio sync generated the wrapper):

```bash
cd android
./gradlew :app:assembleDebug
./gradlew :app:installDebug
```

The repo `.gitignore` already excludes `android/build/`, `android/app/build/`,
`android/.gradle/`, `local.properties`, APKs and keystores.

---

## 2. Pair with the laptop

1. Laptop: `cd laptop && ./scripts/start.sh` → open <http://localhost:8000/>.
   The dashboard shows a **QR code** with the WebSocket URL
   (e.g. `ws://192.168.1.23:8000/ws`).
2. Same network: the most reliable setup for the demo is the **laptop's
   hotspot**; join it from the phone. The QR always contains the right IP
   (Windows hotspot is often `192.168.137.1`, Linux `10.42.0.1`).
3. App → **Setup** → **Scan QR** (rear camera) or type `ws://<ip>:8000/ws` and
   tap **Connect**. The status line shows **● Connected**.
4. If you type an IP only (e.g. `192.168.1.23:8000/ws`), the `ws://` scheme is
   added automatically. `http(s)://` links are converted too.

The app reconnects automatically during a session (status **Reconnecting…**)
and, after reconnecting, resends `config`, `start`, completed goals, parked
thoughts and break/call pauses so the laptop can rebuild the session.

---

## 3. One-time system setup (Android settings)

These cannot be granted from a permission dialog; the Setup screen has buttons
that jump straight to the right settings page.

| What | Where in the app | System page | Notes |
| --- | --- | --- | --- |
| Camera, Physical activity, Phone state, Notifications | **2 · Permissions → Grant camera + activity recognition** | dialog | One dialog. CAMERA + ACTIVITY_RECOGNITION are required for the core demo; READ_PHONE_STATE and POST_NOTIFICATIONS are optional. |
| **App blocking (F4)** | **3 · Android system access → App blocking → Enable** | *Settings → Accessibility → Installed apps → **FocusProof app blocking** → On* | Accessibility service. Shows a full-screen overlay when a blocked app is opened during a session. `canRetrieveWindowContent=false` — it only sees which app is in front. |
| **Do Not Disturb (F4)** | **3 · Do Not Disturb access → Enable** | *Settings → Notifications → Do Not Disturb access → FocusProof → Allow* | Session start sets interruption filter NONE; end/cancel restores ALL. Once granted, the chip reads **Quiet now** and turns DND on immediately. |
| **Restricted settings** (OriginOS / colourOS / iQOO) | If an "Enable" toggle is greyed out | *Settings → Apps → FocusProof → ⋮ menu → **Allow restricted settings***, then retry | The Setup screen also has an **App info** button. |

Blocked apps: **Config → Block during the session** (defaults Instagram, TikTok,
YouTube; WhatsApp available). Persisted in SharedPreferences.

Starred contacts: **Setup → 4 · Starred contact** (names or numbers). Real call
detection needs the **Pause for starred calls** switch and READ_PHONE_STATE. On
modern Android the caller's number is not delivered to third-party apps, so any
incoming call counts as the starred contact; the **Simulate starred call**
button exercises the same pause/resume path without a real call.

---

## 4. Demo map (PRD feature → button)

| PRD | Demo step |
| --- | --- |
| **F1** Connect | Setup → **Scan QR** at the laptop dashboard, or type the URL → **Connect**. |
| **F2 / F12** Calibration + work mode | Config → timer (**1 h 30 m** default, 5 min, **1 min demo**), two goals, mode **Screen / Book / Writing** → **Start 30 s calibration**. Countdown streams frames ("look at your work"); "Skip calibration and start now" skips. On start the app sends `config` then `start`. |
| **F3** Orb + self-view | Session: orb **deep blue** = focused, **amber** = drifting, **red** = distracted, **purple** = break. **Self-view** chip (top right) shows the mirrored front camera with a **red border when distracted**. Tap goals to tick (`goal_done`). Countdown is local and synced from `time_left`. |
| **F3** Pickup | Pick the phone up — accelerometer sends `pickup` immediately (4 s debounce). |
| **F3** Cancel | Bottom **Hold 10 s to cancel** bar → `cancel` + report. |
| **F3** End | **End session** → `end` + report. |
| **F4** Blocking + DND | During a session open Instagram/TikTok/YouTube → overlay "This app is blocked". Notifications are silenced until the session ends. |
| **F5** Starred call | Session **⋮ → Simulate starred call** (≈10 s pause, `call` … `call_end`). With call detection on, real calls do the same. |
| **F7** Music prompt | When the laptop sets `music_prompt:true` the dialog *"Repeated distraction. Play calming music?"* appears → **Yes** starts the calming-music pad, **Not now** declines (`music_answer`). The **Calming music** button on the Session screen does the same thing at any time (tap again to stop). |
| **0.2** Sound nudge | Nothing to press: when the laptop flags `nudge:true`, the phone beeps three soft times (max once per 20 s). Toggle with **⋮ → Sound nudge: on/off**. Silenced during breaks and calls. |
| **0.2** Why | The one-line judge text ("thinking · solving aloud") appears under the orb when the laptop sends `judge`. |
| **F8** Report | Focus %, time, goals, parked thoughts, and (when the laptop sends its `report`) the focused/drifting/distracted/break breakdown. |
| **F9** Break | **Break** button toggles `break` / `break_end`; orb turns purple; pickup detection pauses. |
| **F13** Thought parking | **Park thought** → type → **Park it** (`thought` event), listed again in the report. |

Suggested 60-second video: configure (1 min demo) → calibration → orb blue →
look away until amber/red → self-view with red border → tick a goal → park a
thought → Break (purple) → Simulate starred call → End → report.

---

## 5. Protocol as implemented

Phone → laptop

- Binary: JPEG frames ~480 px wide, ~5 fps, quality 60 (YUV_420_888 → NV21 → JPEG → downscale).
- `{"type":"config","mode":"screen"|"book"|"writing","duration_s":5400,"goals":["…","…"]}`
- `{"event":"start"|"pickup"|"call"|"call_end"|"break"|"break_end"|"cancel"|"end"}`
- `{"event":"goal_done","goal":0}`
- `{"event":"thought","text":"…"}`
- `{"event":"music_answer","accept":true|false}`

Laptop → phone

- `{"type":"hello","ws_url":"…"}` on connect.
- `{"type":"state","state":…,"reason":…,"focus_percent":…,"eye_points":[[x,y],…],"label":…,"elapsed":…,"time_left":…,"music_prompt":…,"focus_streak":…}` ~4×/s.
- 0.2 additions (all optional, absent = off): `"nudge": true|false`, `"nudge_kind": "drowsy"|"blank"|"distracted"`, `"judge": {"ok":bool,"verdict":"studying"|"thinking"|"distracted","confidence":0..1,"why":"…"}`.
- `{"type":"report", …}` after `end` — **laptop change**: the app needs this message to show the server's numbers/breakdown. It is one extra field (`"type": "report"`) in `laptop/focusproof/session.py::Session.report()`; the dashboard ignores unknown fields.

Caveats handled in code:

- OkHttp requires `ws://`; the app normalises user input.
- `eye_points` are used as normalised 0..1 coordinates to draw dots on the orb
  (the laptop currently sends empty arrays, so the focus-% arc is shown instead).
- `music_prompt` is treated as a one-shot offer by the laptop; the app tracks
  "playing" locally and stops the tone at session end.
- Frames are dropped (not queued) while offline; events/`config` are queued and
  flushed when the socket reopens.

---

## 6. File map

```
settings.gradle.kts, build.gradle.kts, gradle.properties, gradle/wrapper/…
app/build.gradle.kts, app/proguard-rules.pro
app/src/main/AndroidManifest.xml
app/src/main/res/values/{strings,colors,themes}.xml
app/src/main/res/xml/accessibility_service_config.xml
app/src/main/res/drawable, mipmap-anydpi*   launcher + notification icon
app/src/main/java/com/focusproof/app/
  MainActivity.kt              single activity; owns the Compose tree and the camera PreviewView
  FocusProofApp.kt             Application
  ui/Theme.kt                  dark Material3 theme, orb palette
  ui/FocusProofRoot.kt         state-machine navigation + QR overlay
  ui/screens/…                 SetupScreen, ConfigScreen, CalibrationScreen, SessionScreen, ReportScreen
  ui/components/…              Orb, GoalList, HoldToCancel (+ DemoChip, WideButton)
  ws/FocusSocket.kt            OkHttp WebSocket (reconnect, queue, binary frames)
  ws/Protocol.kt               JSON models
  camera/CameraStreamer.kt     CameraX preview + ImageAnalysis → JPEG 480 px @5 fps
  session/SessionController.kt the ViewModel (all state)
  session/SessionService.kt    foreground service (camera type) during sessions
  session/PermissionState.kt   runtime + system grant helpers
  focus/PickupDetector.kt      accelerometer pickup
  blocking/AppBlockingService.kt  accessibility overlay, BlockedApp.kt
  dnd/DndController.kt         Do Not Disturb
  call/StarredCallListener.kt  call-state listener (TelephonyCallback / PhoneStateListener)
  qr/QrScanScreen.kt           ML Kit QR scanner
  data/Prefs.kt                SharedPreferences
  audio/CalmTonePlayer.kt      synthesised calm ambient pad (music button + prompt)
  audio/NudgePlayer.kt         synthesised triple beep (SoundPool, quiet)
```

Orb colours (`res/values/colors.xml`): focused `#1B3FD6`, drifting `#F5A524`,
distracted `#E5484D`, break `#7C6CFF`.
