# Privacy Screen

A no-root Android privacy screen app (v0.1.0).

## What it does
- **Privacy filter overlay** — a full-screen tinted overlay over every app. Adjustable darkness (10–95%) and colour (Black, Navy, Warm Brown) so people beside you can't read your screen.
- **Panic Hide** — instantly covers the whole screen with opaque black. Trigger it by:
  - shaking the phone (toggleable),
  - tapping the floating bubble,
  - tapping **Panic Hide** in the notification, or
  - **Panic Hide Now** in the app.
  - Get it back: **double-tap** the black screen, tap **Restore** in the notification, or tap the floating bubble.
- **Floating bubble** — draggable ◉ bubble. Tap = toggle panic hide. Long-press = stop the service.
- **Quick Settings tile** — toggle the filter from Quick Settings.
- **Persistent notification** — Panic Hide / Restore / Stop actions.

## Install
1. Install the APK (`PrivacyScreen-debug-0.1.0.apk`) — allow "Install unknown apps" for your file manager/browser if Android asks.
2. Open **Privacy Screen**.
3. Tap **Grant overlay permission** and allow "Display over other apps".
4. On Android 13+, allow notifications if prompted (so you can use the Restore action).
5. Set darkness/colour, tap **Start Privacy Filter**.
6. Optional: swipe down twice → edit Quick Settings tiles → add **Privacy Screen**.

## Permissions
- **Display over other apps** (`SYSTEM_ALERT_WINDOW`) — required for the filter, bubble and panic screen.
- **Foreground service** — keeps the filter running with a visible notification.
- **Notifications** — the persistent control notification.
- **Vibrate** — a short buzz when Panic Hide triggers.

No internet permission. No data leaves the phone. Settings are stored only in the app's own SharedPreferences.

## Known limits
- The overlay cannot cover some secure system dialogs (e.g. some permission prompts, lock screen, FLAG_SECURE windows) — Android reserves those.
- Panic Hide is an overlay, not a lock: it hides what's on screen but doesn't lock the phone or stop audio. Use your lock screen for real security.
- Very high darkness makes your own screen hard to read outdoors — that's physics, not a bug.
- Shake detection uses the accelerometer while the filter runs; threshold ~2.7g with a 1-second debounce to avoid false triggers.

## Build
Built with GitHub Actions (Android Debug Build workflow), same pattern as RemotePhone: Kotlin, plain Views, Gradle 8.11.1, AGP 8.9.1, compileSdk 36, minSdk 26, targetSdk 34.
