# Privacy Screen

A no-root Android privacy screen app (v0.2.1).

## v0.2.1 — crash hardening + crash log
v0.2.0 shut down on a real phone, so v0.2.1 hardens the likely failure points (typed `startForeground` on Android 14+ with fallbacks, guarded foreground-service starts from the app / tile / widget / boot receiver, runtime notification-permission request, ML Kit face detection that disables itself instead of crashing, fully guarded sensor registration) and adds **crash capture**: any uncaught crash is saved by a custom `Application` handler, and the next time you open the app the full crash log appears at the **top of the screen** with **Copy crash log** / **Clear crash log** buttons — copy it and send it to Bodhi so the real cause can be fixed.

## What it does

### Filter (from v0.1, still here)
- **Privacy filter overlay** — full-screen tinted overlay over every app. Adjustable darkness (10–95%) and colour (Black, Navy, Warm Brown).
- **Panic Hide** — instantly covers the whole screen. Trigger by shake, floating bubble tap, notification action, or **Panic Hide Now** in the app. Restore by double-tap, notification **Restore**, or the bubble.
- **Floating bubble** — draggable ◉ bubble. Tap = toggle panic. Long-press = stop.
- **Quick Settings tile** and a persistent notification with Panic Hide / Restore / Stop.

### Smart pack (v0.2)
- **Per-app auto-on** — tick apps in the list (banking, messages, …); while auto-on is enabled the service polls Usage Stats about once a second and shows the filter only when a chosen app is in the foreground. Needs the **Usage Access** permission (button in the app opens the right settings page; status is shown). While auto-on is on, it overrides the manual filter visibility (opening Privacy Screen itself never changes the filter state).
- **Profiles** — Banking (black, 90%), Public (black, 70% + dot pattern), Night (warm brown, 40%), plus **My Profile**: save your current settings and re-apply them in one tap.
- **Peek strip mode** — the screen is dimmed except a clear ~180dp reading band. Drag the ↕ handle on the right edge to move the band; your touches still pass through everywhere.
- **Pattern overlays** — None / Dots (dot-matrix grid) / Lines (fine horizontal lines) drawn over the tint to further break up side-angle readability.

### Anti-peep pack (v0.2)
- **Second-face auto-hide** — optional (default OFF). While the filter runs, the front camera is sampled at low resolution (~640×480, throttled) and **ML Kit face detection runs entirely on-device**. If 2 or more faces are detected, Panic Hide triggers. **No image is ever stored, uploaded or transmitted** — frames exist only in memory long enough to count faces. Needs the Camera permission. Expect some extra battery use while it's on.
- **Decoy panic screens** — instead of plain black, panic can show: **Fake Updating** (drawn spinner, "Updating system… 47%", progress bar), **Fake Home** (drawn grid of colourful fake app icons with a clock), or **Cracked** (drawn crack lines on black). All drawn with Canvas — no image assets.
- **PIN restore** — optional 4-digit PIN. Stored only as a **salted SHA-256 hash**, never in plaintext. When set, every restore path (double-tap, bubble, notification Restore) first brings up a numeric PIN pad drawn on the panic screen; the right PIN restores, a wrong one clears and buzzes.
- **Flip to hide** — turn the phone face-down for ~0.6s to trigger panic. **Shake sensitivity** is now Low / Med / High (≈3.2g / 2.7g / 2.2g) instead of a fixed threshold.

### Polish (v0.2)
- **Start on boot** — optional; starts the filter after reboot if the toggle is on and overlay permission is granted.
- **Home-screen widget** — "Privacy" widget with one tap to start/stop the filter.
- **Brightness dip** — optional; while the filter runs, system brightness is lowered to ~30% and restored when the filter stops. Needs the "Modify system settings" (WRITE_SETTINGS) grant; the app sends you to the right screen. All failures are guarded — a brightness error can never crash the filter.
- **Edge darkening** — optional gradient that makes the screen edges noticeably darker than the centre.

## Install
1. Install the APK (`PrivacyScreen-debug-0.2.1.apk`) — allow "Install unknown apps" if Android asks.
2. Open **Privacy Screen**.
3. Tap **Grant overlay permission** and allow "Display over other apps".
4. On Android 13+, allow notifications if prompted.
5. Optional grants, only for the features that need them: Usage Access (per-app auto-on), Camera (second-face detection), Modify system settings (brightness dip).
6. Set it up, tap **Start Privacy Filter**.

## Permissions
- **Display over other apps** (`SYSTEM_ALERT_WINDOW`) — the filter, bubble, peek handle and panic screen.
- **Foreground service** — keeps the filter running with a visible notification.
- **Notifications** — the persistent control notification.
- **Vibrate** — a short buzz when Panic Hide triggers or a wrong PIN is entered.
- **Camera** (`CAMERA`) — only for second-face auto-hide, only while that toggle is on. On-device processing only.
- **Usage Stats** (`PACKAGE_USAGE_STATS`) — only for per-app auto-on; reads which app is in the foreground, nothing else.
- **Boot completed** (`RECEIVE_BOOT_COMPLETED`) — only for the start-on-boot toggle.
- **Write settings** (`WRITE_SETTINGS`) — only for the optional brightness dip.

No internet permission — the INTERNET / ACCESS_NETWORK_STATE permissions that ML Kit's libraries would normally merge in are explicitly stripped from the manifest, and nothing you do in the app leaves the phone. ML Kit's bundled face model runs fully on-device. Settings live only in the app's own SharedPreferences.

## Known limits
- The overlay cannot cover some secure system dialogs (e.g. some permission prompts, lock screen, FLAG_SECURE windows) — Android reserves those.
- Panic Hide is an overlay, not a lock: it hides what's on screen but doesn't lock the phone or stop audio. Use your lock screen for real security.
- Face detection needs reasonable light and the second face roughly facing the front camera; sunglasses / extreme angles can fool it either way. It's a deterrent, not a guarantee.
- Per-app auto-on polls about once a second, so there can be a brief moment before the filter appears when switching apps.
- Very high darkness makes your own screen hard to read outdoors — that's physics, not a bug.

## Build
Built with GitHub Actions (Android Debug Build workflow), same pattern as RemotePhone: Kotlin, plain Views, Gradle 8.11.1, AGP 8.9.1, compileSdk 36, minSdk 26, targetSdk 34. Dependencies: androidx core-ktx + ML Kit face-detection 16.1.7.
