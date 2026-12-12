# Android Architecture

Confidence: all items below are `verified` (read directly in the code).

## Overview

Single-module Android application (`:app`), Java 17, package
`com.mraulio.gbcameramanager`. Build: Gradle 9.4.1 wrapper, AGP 9.2.1,
compileSdk 36 / minSdk 23 / targetSdk 35, ViewBinding, Material Design,
Navigation component (single `MainActivity` + fragments under
`app/src/main/res/navigation/mobile_navigation.xml`).

Versions live in `gradle.properties` (`app.versionName`, `app.versionCode`);
release builds can override them with the `releaseVersionName`/`releaseVersionCode`
Gradle properties (the CI workflow passes `-PreleaseVersionName`).

## Main packages (`app/src/main/java/com/mraulio/gbcameramanager/`)

| Package | Role |
|---|---|
| `gbxcart/` | USB reader protocols, firmware identification, live-camera frame capture, clock profiles, GBFlash firmware update, video/audio recording |
| `ui/usbserial/` | USB device detection (`CameraUsbDevices`), connection and live-camera UI (`UsbSerialFragment`), clone-tolerant CH34x port (`CompatibleCh34xSerialPort`), live view helpers |
| `sessions/` | Capture orchestration (`CaptureSessionManager`), panorama controller/composer/repository |
| `sensor/` | `OrientationTracker` (Android SensorManager, rotation vector with fallbacks) for panorama mode |
| `db/` | Room database `AppDatabase` (version 10) with entities `GbcImage`, `GbcPalette`, `GbcFrame`, `ImageData`, `PanoramaSession`, `PanoramaFrame`; DAOs in the same package; schemas exported to `app/schemas/` |
| `model/` | Plain data model classes |
| `backup/` | Automatic backup scheduler (`WorkManager`) and media/settings backup |
| `samba/` | Samba network sync (jcifs-ng) |
| `diagnostics/` | Diagnostic report generation, review dialog and email sharing |
| `utils/` | Generic helpers, including `AppTask` (AsyncTask replacement on a cached thread pool) |

## Threading model (live camera)

- `utils/AppTask.java`: static cached `ExecutorService` + main `Handler`;
  `bindToLifecycle()` cancels work on `ON_DESTROY`.
- Serial capture: `GBxCartCommands.LiveCameraAsyncTask` (extends `AppTask`)
  runs the whole capture loop on one pool thread; capture requests are paced via
  synchronized request/ack methods.
- Preview decoding: a single-thread executor inside the same class with a
  "latest frame wins" `AtomicReference` back-pressure; results posted to the UI
  via `publishProgress`.
- Video encoding: `LiveCameraRecording` spawns a dedicated thread running
  `LiveVideoEncoder` (MediaCodec `video/avc` + `MediaMuxer`).
- Audio: separate thread running `LiveAudioRecorder`; muxed afterwards by
  `LiveAudioVideoMuxer.merge`.
- Arduino/Pico GB Serial streaming: usb-serial-for-android
  `SerialInputOutputManager` callbacks, hopped to the UI thread.

## CI/CD

`.github/workflows/android-release.yml`: builds `assembleRelease` on `v*` tags
or manual dispatch, JDK Temurin 21, signs with repository secrets
(`ANDROID_KEYSTORE_*`), publishes a GitHub release with
`softprops/action-gh-release@v2`. Tests are **not** run in CI.

## Signing

`app/build.gradle` fills the `release` signing config only when all four
`android.release.*` Gradle properties or all four `ANDROID_RELEASE_*`
environment variables are present; otherwise debug and release builds fall back
to the debug key. CI hard-fails rather than publishing a debug-signed APK.
