# Insta360 Flow 2 gimbal compatibility

Owner request (2026-12-29): determine how far the app can support the Insta360
Flow 2 stabilizer, with a non-intrusive compatibility test first. This file is
the technical record of that investigation and the plan for the hardware test.

## 1. App-side audit (all `verified`, read in the code)

- The app has **no Bluetooth code and no Bluetooth permissions**
  (`AndroidManifest.xml`: CAMERA, RECORD_AUDIO, INTERNET, POST_NOTIFICATIONS,
  READ_MEDIA_*). Nothing conflicts with receiving input from a Bluetooth HID
  device — Android delivers those events through the standard input pipeline
  with **no permission and no dependency**.
- `MainActivity` had **no key-event handling at all** (no
  `dispatchKeyEvent`/`onKeyDown`/`onGenericMotionEvent`); `KeyEvent` appeared
  only in `onEditorAction` text-field callbacks (gallery/palette/import
  dialogs). An event hook therefore conflicts with nothing.
- Capture entry points are isolated in `UsbSerialFragment`:
  `runLiveCapture()` (single shutter button, dispatches per capture mode),
  `captureGbxCartLiveCameraPhoto()` (photo), `toggleGbxCartRecording()` /
  `startGbxCartRecording()` (video), `fireSelfTimerCapture()` (self-timer
  reuses the photo path), `togglePanoramaSession()` (panorama). A future gimbal
  mapping can call exactly these methods — no pipeline change.
- Phone camera source is Camera2 (`PhoneCameraSimulator`), with zoom
  (`setZoomRatio`) and torch (`PhoneTorch`) already exposed.

## 2. How the Flow 2 talks to Android (`documented`, official Insta360 sources)

Sources: onlinemanual.insta360.com/flow2 pages "Bluetooth Connection",
"Button Instructions", "Compatibility with Third-Party Apps", "Mobile Phone
Compatibility FAQ" and the Flow 2 user manual / EN-Flow2Series.pdf (read
2026-12-29).

- The gimbal has **two connection modes**:
  1. **Insta360 app** — proprietary BLE GATT protocol, one connection at a
     time, full features (Deep Track 4.0, modes, zoom wheel as zoom...). Not
     interceptable by a third-party app.
  2. **System Bluetooth** (Settings > Bluetooth) — documented to work without
     the Insta360 app: "After pairing via the phone's system Bluetooth,
     functions such as photo taking, video recording, and gimbal stabilization
     can be used".
- On Android there is a **"Camera Quick Start"** feature (off by default):
     after a system-Bluetooth pairing, powering on the gimbal **opens the
     native camera app**. Android treats the gimbal as an *input device*.
- Official mobile compatibility FAQ: "The gimbal can pair with an Android
  phone via Bluetooth to control the phone's native camera for photo-taking",
  with per-model variations for zooming / mode switching / front-back camera
  switching. When using the native camera "some button operations may be
  temporarily unavailable, with full button functionality available through
  the Insta360 app".
- On Android, **tracking in third-party camera apps is not supported**
  (requires the Insta360 app's Live Mode or the optional AI Tracker). This is
  unrelated to the shutter: input events go to whatever app is in the
  foreground, no Insta360 SDK needed.
- Flow 2 buttons: Shutter (photo / start-stop video, long press burst),
  Trigger (double = recenter, triple = flip, long = lock mode), C button
  (one-click 270, barrel roll), Switch button (orientation, front/back camera
  in the Insta360 app), Power/M (gimbal modes), joystick, zoom wheel.
- Bluetooth reset (pairing problems): hold Trigger + Shutter for 3 s.
- The Fairphone 5 is **not** in Insta360's tested phone list (which covers
  Samsung, Pixel, Xiaomi, Huawei/Honor, OPPO, vivo, OnePlus, realme, Nothing,
  MEIZU). Android 15 and Bluetooth 5.0 satisfy the stated requirements
  (Android 7+, BT 5.0), but there is **no official guarantee for the FP5**.

## 3. What is still unknown (`hypothesis` / `unknown`)

- The **exact input events** the Flow 2 sends in system-Bluetooth mode
  (`KEYCODE_VOLUME_UP`? `KEYCODE_CAMERA`? HID consumer usages? joystick
  axes for the wheel?) — Insta360 does not document them. Must be observed.
- Which buttons emit events to Android at all (the shutter is the only one
  documented for the native camera path).
- Whether events are also delivered while the Insta360 app holds the
  proprietary connection (probably not: the PyPI `insta360-flow-pro2`
  reverse-engineering project documents a one-connection-at-a-time custom
  GATT protocol for app mode).
- Behaviour on the Fairphone 5 specifically.

**Do not implement any command mapping before these are verified on the
physical hardware** (owner's rule).

## 4. Diagnostic prototype (`verified` in code, not yet on hardware)

`GimbalInputDiagnostic` (new `gimbal/` package, shipped in every build — the
owner's beta-channel update routine only produces release builds, so a
debug-only entry would never reach the phone):

- `MainActivity` overrides `dispatchKeyEvent` / `dispatchGenericMotionEvent`
  and forwards each event to `GimbalInputDiagnostic`. When the test mode is
  **off** (the default, and always in release), the handlers return false and
  the app behaves exactly as before. When the test mode is **on**, every event
  is logged to Logcat (tag `GimbalDiag`) and the dialog, then consumed — so a
  gimbal button can never trigger navigation or capture during the test.
  The dialog window is made non-focusable (`FLAG_NOT_FOCUSABLE`) so key events
  keep reaching the activity's window — a focusable dialog window would capture
  them before the diagnostic hook. BACK closes the diagnostic.
- The dialog lists all input devices known to Android (`InputManager`:
  id, name, sources, vendor/product id on API 29+) — no Bluetooth permission
  needed — and classifies each key event as a `CANDIDATE` (known shutter-style
  keycode) or `UNKNOWN`, with keycode name, action, repeat count, device and
  source. Generic motion events (joystick axes, wheel scrolls) are dumped
  with their axis values.
- Entry point: Settings > Diagnostics > "Gimbal input diagnostic", inert until
  the test mode is explicitly started.

Unit tests: `GimbalInputDiagnosticTest` (JVM, 3 tests) pin the classification
logic only — they say nothing about the real Flow 2.

## 5. Hardware test procedure (Fairphone 5 / Android 15)

1. Update the phone through the usual routine (push to the `beta` branch →
   CI publishes a release-signed prerelease → `adb install -r`; the release
   keystore is not on the dev machine, so debug builds cannot update the
   installed release-signed app).
2. Pair the Flow 2 **via system Bluetooth** (Settings > Bluetooth), *not*
   through the Insta360 app. If it was previously app-paired, reset the
   gimbal's Bluetooth first (Trigger + Shutter 3 s).
3. Settings > Diagnostics > "Gimbal input diagnostic (debug)" > **Start test
   mode**. Check the device list for the gimbal entry (name typically
   `Flow ****`).
4. Press each control once: Shutter (short, then long), Trigger (single,
   double, triple, long), C button, Switch button (single, double, triple),
   Power/M, joystick (all directions), zoom wheel. Note the logged events
   (screen + `adb logcat -s GimbalDiag`).
5. Repeat with the Insta360 app connected instead of system Bluetooth, and
   with the app in the background, to know which mode sends what.
6. Stop the test mode, close the dialog, verify normal app behaviour
   (navigation, volume keys) is untouched.

### Expected results / validation criteria

- At minimum the **Shutter** produces a repeatable key event pair (DOWN/UP)
  with a stable keycode — that is the candidate photo trigger.
- Consumed events cause no volume change, no navigation and no capture.
- If no event at all arrives in system-Bluetooth mode on the FP5, the
  HID-interception approach is dead on this device: document the limit and
  stop (no SDK integration — the proprietary protocol would be out of scope).

## 6. Proposed final integration (Phase 4, after the test passes)

- `GimbalInputMapper` (same `gimbal/` package): maps verified keycodes to the
  existing capture entry points — Shutter -> photo
  (`captureGbxCartLiveCameraPhoto()` via `runLiveCapture()`), video control
  per what the hardware test reveals, other buttons configurable.
- Active **only** on the live camera screen with the live view running, and
  only for events whose `InputDevice` matches the gimbal (device id/name
  captured during the diagnostic). Off by default; opt-in in settings,
  persisted in the existing `SharedPreferences`.
- Telemetry: `Telemetry.record("gimbal_command", ...)` like every other UI
  action.
- No new permission, no new dependency, no USB/GB-camera pipeline change.
