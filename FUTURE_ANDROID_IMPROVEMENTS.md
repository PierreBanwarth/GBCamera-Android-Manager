# Future Android Improvements

This roadmap focuses on remaining Android platform work. It excludes migrations already completed in the current codebase.

## 1. Audit shared-file storage and exports

The app already uses app-specific external directories for working files, `MediaStore` for published media and backups, and the Storage Access Framework for user-selected locations. The remaining work is to verify that each file type has the intended visibility, persistence, and export behavior across Android versions.

Planned work:
- Inventory where photos, videos, saves, dumps, palettes, frames, and backups are created and whether each should be app-private or user-visible.
- Verify that user-visible files are published through `MediaStore` or written to a user-selected SAF location, and that app-private working data is not exposed as an export.
- Test export, restore, rename, and deletion flows across supported Android versions, including scoped-storage permission behavior.
- Document any intentional compatibility requirements before changing storage permissions or paths.

Expected benefits:
- Predictable file visibility and persistence.
- Fewer storage permission surprises.
- Safer exports and backups without breaking existing user workflows.

## 2. Harden USB and live-capture lifecycle

The USB connection and camera capture involve multiple serial ports, background work, and hardware that can be detached at any time. Firmware sessions are now scoped to a port and cleared during normal connection cleanup, but lifecycle behavior should be tested under interruption and device changes.

Planned work:
- Test detach, reconnect, permission revocation, app backgrounding, and fragment recreation while probing or capturing.
- Ensure active serial tasks stop before their port or USB connection is closed, and that stale callbacks cannot update a newer connection's UI.
- Keep firmware capabilities and the selected hardware profile tied to the exact connection used by each operation.
- Add diagnostics for lifecycle transitions that currently fail without a clear recovery action.

Expected benefits:
- Fewer stuck or stale USB sessions.
- Reliable recovery after disconnects and app lifecycle changes.
- Clearer diagnosis of reader-specific failures.

## 3. Improve the app's background-task abstraction

The code does not use Android's deprecated `AsyncTask`; it uses a project-local `AppTask` backed by an `ExecutorService`. Several operations still need stronger lifecycle ownership and cancellation semantics.

Planned work:
- Audit tasks that retain `Fragment`, `View`, or `Context` references while running.
- Make cancellation cooperative for long-running USB and file operations, and ensure resources are closed on cancellation.
- Deliver UI state through lifecycle-aware owners where appropriate.
- Choose execution mechanisms by job type: keep interactive USB capture bound to the active connection, and use WorkManager only for deferrable work that should survive process death.

Expected benefits:
- Fewer leaks and stale UI updates.
- More predictable cancellation and cleanup.
- Better behavior during rotation, navigation, and process recreation.

## 4. Verify import and URI handling

The app already uses Activity Result APIs for file picking, including `OpenDocument`. Remaining work is to ensure all entry points handle content URIs consistently, including files opened from other apps.

Planned work:
- Exercise imports through the picker, Android shares, and file-open intents using `content://` URIs.
- Verify persisted URI permissions where an operation needs access after the picker result.
- Avoid converting content URIs to filesystem paths; stream data through `ContentResolver` where possible.
- Add tests for cancellation, inaccessible providers, large files, and unsupported formats.

Expected benefits:
- More reliable imports across document providers.
- Fewer lifecycle and permission edge cases.
- Consistent behavior for files shared into the app.

## 5. Review notification and long-running-work feedback

The app declares and requests `POST_NOTIFICATIONS` on Android 13+, and its notification helpers check the permission before posting. Revisit this area when adding background operations or when testing identifies unclear progress or completion feedback.

Planned work:
- Test notification behavior when permission is granted, denied, or later revoked.
- Keep notification permission optional for operations that can complete visibly in the foreground.
- Evaluate foreground services only for user-visible work that must continue after the app leaves the foreground, following current Android requirements.

Expected benefits:
- Clear feedback without unnecessary permission prompts.
- Correct handling of long-running operations on current Android versions.

## Completed platform work

- The app builds with `compileSdk 36` and `targetSdk 35`, with `minSdk 23`.
- Java source and target compatibility are already set to Java 17.
- File picking already uses Activity Result APIs; no `startActivityForResult(...)` usage remains.
- Shared media and backup flows already use `MediaStore` and/or the Storage Access Framework.
- Android 13+ notification permission handling is present.

These items should be revisited only if new platform requirements or concrete regressions justify further changes.
