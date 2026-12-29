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

Hardware test performed 2026-12-29 (Fairphone 5, Android 15, Flow 2 unit
"3Y89NB", paired via system Bluetooth, diagnostic build 1.9.6-beta.1) —
results in §5b. Remaining unknowns:

- Whether the `KEYCODE_UNKNOWN` (code 0) events come from the Trigger (timing
  suggests it) — needs a diagnostic build that logs the scan code / HID usage.
- Whether a long Shutter press sends repeats (candidate for a video toggle) —
  not observed in the two passes.
- Whether anything at all is delivered while the Insta360 app holds the
  proprietary connection (not tested).

**Do not implement any command mapping beyond the verified events below.**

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

## 5b. Hardware test results (`verified`, 2026-12-29)

Fairphone 5 / Android 15 / Flow 2 "3Y89NB", system Bluetooth pairing, app
1.9.6-beta.1 (release-signed beta channel), two unguided passes plus one
partially guided pass. The gimbal appears as an Android input device
`"Flow 2 3Y89NB"`, source keyboard (0x101).

| Gimbal control | Android event observed | Conclusion |
|---|---|---|
| Shutter, short press | `KEYCODE_VOLUME_DOWN` (25), scan 114, clean DOWN/UP pair | Usable as the photo trigger |
| Zoom wheel | `KEYCODE_ZOOM_IN` (168) / `KEYCODE_ZOOM_OUT` (169); continuous turns emit auto-repeat (36 repeats measured on one gesture), single detents emit one DOWN/UP | Usable for zoom with repeat throttling |
| Unknown control (probably Trigger) | `KEYCODE_UNKNOWN` (code 0), **scan 241**, DOWN/UP pair | Emitted but unmapped by Android; identifiable by scan code if a mapping is ever wanted |
| Trigger double/triple/long, C button, Switch button, Power/M, joystick | Nothing | Handled inside the gimbal; never reach Android |
| Video control | Nothing observed | **No video start/stop path in system Bluetooth mode** — the main limit |

Second pass on 1.9.6-beta.2 validated the mapper end to end on hardware:
zoom commands throttled at one step per ~150 ms, one shutter command per
press, no event from any other device consumed.

Notes: events are delivered only to the foreground app (standard input
pipeline), no Bluetooth permission involved. Behaviour untested while the
Insta360 app holds its proprietary connection.

## 6. Final integration (implemented after the hardware test passed)

- `GimbalInputMapper` (same `gimbal/` package) maps the verified events:
  - `KEYCODE_VOLUME_DOWN` from the gimbal's InputDevice -> the same action
    as the on-screen shutter button (`runLiveCapture()`), so the result
    follows the capture mode: photo, video start/stop, panorama toggle.
  - `KEYCODE_ZOOM_IN`/`ZOOM_OUT` -> the phone-camera zoom target steps by
    x1.25 / 0.8 (clamped, persisted in `zoom_ratio` at the end of the ramp)
    and is then **animated** in the fragment (`gimbalZoomTick`: 30% of the
    remaining distance every 50 ms) — the preview runs at Game Boy frame
    rates, so the interpolated ramp reads much smoother than one jump per
    wheel detent. The mapper still throttles target updates to one per
    150 ms (the wheel emits up to ~20 repeats/s).
  - `KEYCODE_UNKNOWN` + scan code 241 (the button Android leaves unmapped;
    probably the Trigger) -> capture-mode toggle between photo and video
    (`setLiveCaptureMode()`; panorama keeps its own flow). One command per
    press, `toggle_photo_video` telemetry.
- Guards: opt-in setting `gimbal_shutter` in the `LiveCamera` preferences
  (Settings > Live camera, default off); events filtered to the gimbal's
  input device (name starting with "Flow" — the phone's own volume rocker
  is untouched); delegate registered only while the live camera fragment is
  started and its methods guard on the live session being active.
  The DOWN carries the command, the matching UP is consumed with it so a
  mapped key never changes the media volume.
- The scan-241 button's identity is still presumed (probably the Trigger):
  a labelled single-button pass was never run. The mapping keys on the scan
  code itself, so a mis-identification would only change which physical
  button does the toggle — to confirm, press the Trigger alone in the
  diagnostic and check the scan code.
- Telemetry: `gimbal_command` with the command name; Logcat tag `GimbalDiag`.
- No new permission, no new dependency, no USB/GB-camera pipeline change.
