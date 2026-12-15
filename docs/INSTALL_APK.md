# Installing the APK on your phone

The debug APK is at:

```
android/app/build/outputs/apk/debug/app-debug.apk
```

It is signed with the Android debug key and zipaligned, so it installs on any
device with **Android 8.0+**.

## Fastest: send it to the phone

1. On the laptop, serve the folder:
   ```bash
   cd android/app/build/outputs/apk/debug
   python3 -m http.server 8080
   ```
2. On the phone browser (same Wi-Fi), open `http://<laptop-ip>:8080/app-debug.apk`.
3. Tap the download → open it → allow **Install unknown apps** for the browser.
   On iQOO/OriginOS, if the toggle is greyed out: App info → ⋮ → *Allow restricted settings*.

Or just copy the APK to Drive / WhatsApp / USB and tap it.

## With a cable

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

## With Android Studio (QR pairing)

Developer options → Wireless debugging → *Pair device with QR code*, then
select your phone in Studio and press Run. This is the only QR that installs
apps; the FocusProof QR in the dashboard is **pairing**, not installation.

## After installing

1. Open **FocusProof** → grant Camera + Activity Recognition.
2. Start the laptop server (`cd laptop && ./scripts/start.sh`), laptop on the
   phone's hotspot.
3. Alarm the QR on the dashboard → **Scan QR** in the app.
4. Enable **app blocking**: Settings → Accessibility → FocusProof → On.
5. Allow **Do Not Disturb access**: Settings → Notifications → DND access.
