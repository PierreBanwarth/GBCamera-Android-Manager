# Navigation audit — GBCamera Android Manager

Documentation only (owner feedback item 4, 2026-12). This walk-through was done
by reading the code, not by tapping on hardware: every path below cites the
class/layout that implements it. Confidence: **verified** (code read) for all
paths; nothing was tested on the device for this audit.

## 1. App structure (verified in code)

- Single activity `MainActivity` + fragments, Navigation component
  (`app/src/main/res/navigation/mobile_navigation.xml`).
- Start destination: `nav_camera` → `ui.usbserial.CameraFragment` (subclass of
  `UsbSerialFragment`); the live view auto-opens on every arrival
  (`UsbSerialFragment.shouldOpenCameraOnStart`). `nav_usbserial` →
  `ui.usbserial.UsbSerialFragment` also auto-opens the live view, but keeps the
  raw-USB mode selector and its own stop button (`isCameraDestination()`).
- Global navigation: the navigation drawer (`activity_main_drawer.xml`,
  11 destinations), opened from the app bar hamburger or, inside the gallery,
  from the floating `galleryFloatingNavigation` button
  (`GalleryFragment` → `MainActivity.openGalleryNavigation()`).
- Top-level destinations (hamburger instead of back arrow,
  `AppBarConfiguration` in `MainActivity.onCreate`): `nav_camera`,
  `nav_gallery`, `nav_gbstorage`. All other destinations get an up arrow
  (`onSupportNavigateUp` → `NavigationUI.navigateUp`).
- Two drawer entries are hidden unless enabled in Settings
  (`updateNavigationView`): `nav_extra_gallery` (Extra gallery) and
  `nav_gbstorage` (GB Storage).
- The diagnostics report is reachable from **every** screen: the toolbar bug
  icon is force-added in `MainActivity.onCreateOptionsMenu`
  (`action_diagnostic_report` → `DiagnosticReportReview.show`).

## 2. Tap counts

"Tap" = one user tap; opening the drawer counts as one tap, then one tap per
destination. Selection taps are counted as one long-press + the number of extra
photos selected (n).

### From the live view home (`nav_camera`, live view open)

| Feature | Path | Taps |
|---|---|---|
| Gallery grid | live `btnGbxCartLiveGallery` → `nav_gallery` | 1 |
| Latest photo (viewer) | same button, `openLatestMedia=true` (`GalleryFragment.ARG_OPEN_LATEST_MEDIA`) | 1 |
| Community gallery | live `btnGbxCartLiveCommunity` → `nav_community` | 1 |
| Diagnostics report | toolbar bug icon | 1 |
| Photo profiles | scene profile carousel edit button → `nav_profile_manager` (`UsbSerialFragment.setupSceneProfileCarousel`) | 1 |
| Live settings / palette / framing grid / self-timer / flash | live-view buttons (`btnGbxCartLiveSettings`, `btnGbxCartLivePalette`, `btnLiveFramingGrid`, `btnLiveCameraSelfTimer`, `btnGbxCartLiveFlash`) | 1 each |
| Import files (`.sav`/images) | drawer → `nav_import` (`ui.importFile.ImportFragment`) | 2 |
| Settings | drawer → `nav_settings` (`ui.settings.SettingsFragment`) | 2 |
| Palettes / Frames | drawer → `nav_palettes` / `nav_frames` | 2 |
| Save manager | drawer → `nav_savmanager` (`ui.savemanager.SaveManagerFragment`) | 2 |
| Extra gallery / GB Storage (if enabled) | drawer | 2 |
| **Import cartridge photos** | drawer → USB Serial → stop live view (`btnGbxCartLiveStop`, local on `nav_usbserial`) → mode radio (`rbGbx`…`rbPicoGbSerial`) → read (`btnReadRam` / `btnReadPicNRec`…) → confirm import (`ImagesImportDialog`) | 5 + 1 |
| Print one photo | gallery (1) → open viewer (1) → edit (1, `MainImageDialog` inline editor) → print (1) — only if `printingEnabled` in Settings | 4 |
| Publish one photo | gallery (1) → viewer (1) → publish (1) → confirm (1) (`GalleryMediaViewer.showPublishDialog`) | 4 |
| Batch publish (new, multi-select) | gallery (1) → long-press (1) + (n−1) taps → tools (`galleryFloatingTools`) (1) → "Publish selection" (1) → confirm (1) | 4 + n |

### From the gallery grid (`nav_gallery`, `GalleryFragment`)

| Feature | Path | Taps |
|---|---|---|
| Live view | `galleryFloatingCamera` → `nav_camera` | 1 |
| Diagnostics report | toolbar bug icon | 1 |
| Filter / sort / info / multi-edit | floating buttons `galleryFloatingFilter` / `galleryFloatingSort` / `galleryFloatingInfo` / `galleryFloatingMultiEdit` | 1 (+2 in the popup) |
| Batch tools (collage, GIF, delete, duplicate, JSON, fusion, sync, publish) | `galleryFloatingTools` popup (`gallery_menu.xml`) | 1 (+1) |
| Photo editor / export | tap photo → `GalleryMediaViewer` → `btnGalleryViewerEdit` → `MainImageDialog` | 2 |
| Community gallery | drawer → `nav_community` | 2 |
| Import files | drawer → `nav_import` | 2 |
| Import cartridge photos | drawer → USB Serial → stop → mode → read → confirm | 5 + 1 |
| Settings / Palettes / Frames / Save manager | drawer | 2 |
| Extra gallery / GB Storage (if enabled) | drawer | 2 |
| Publish from viewer | open (1) → publish (1) → confirm (1) | 3 |

## 3. Incoherences observed

1. **Cartridge import is far from the home screen.** The historical core
   feature (read the photos off a cartridge) needs 5 taps from the live-view
   home, and the path goes through a destination ("USB Serial") whose name
   does not say "import". Nothing on the live view exposes it. The three
   import paths are also spread over three screens: `ImportFragment` (files),
   `UsbSerialFragment` raw-USB modes (cartridge), `SaveManagerFragment`
   (photo dumps from `.sav` files).
2. **Two near-identical camera destinations.** `nav_camera` and
   `nav_usbserial` are the same fragment class; both auto-open the live view.
   The only difference is the raw-USB mode selector (hidden on `nav_camera`).
   A user choosing "USB Serial" from the drawer lands on the live camera and
   may not realize the cartridge tools appear only after stopping the live
   view. (The behavior itself is an owner requirement — AGENTS.md §2 — but
   the drawer naming/affordance is a source of confusion.)
3. **Dead ends.** `CommunityFragment`, `SettingsFragment`, `PalettesFragment`,
   `FramesFragment`, `ImportFragment`, `SaveManagerFragment`,
   `ProfileManagerFragment`, `ExtraGalleryFragment` have no on-screen control
   that returns to the previous screen: only the system back gesture / up
   arrow. In particular the community gallery — reachable in 1 tap from the
   live view — offers no "back to live view" button, so the round trip is
   1 tap out, 2 taps back (drawer → Camera).
4. **Duplicated entry points (some intentional, some noise).**
   - Live view → gallery: both `btnGbxCartLiveGallery` and `btnGbxCartLiveStop`
     (on `nav_camera`) navigate to `nav_gallery` — intentional, but two
     buttons with the same destination.
   - Gallery → live view: `galleryFloatingCamera` and the viewer's
     `btnGalleryViewerCamera`.
   - Diagnostics: toolbar bug icon (all screens) **and**
     `btnLiveCameraCopyDiagnostics` on the live-view failure screen.
   - Community: live-view button + drawer + publish success dialog link
     (`GalleryMediaViewer.showPublishedDialog` → `photoPageUrl`).
   - "Import" exists both as a drawer destination (files) and as cartridge
     actions on the raw-USB screen and as `.sav` handling in the save manager.
5. **Back behavior inconsistencies.**
   - Top-level destinations use the hamburger; every other destination uses
     an up arrow that pops the back stack — so "up" from `nav_usbserial` can
     lead to different places depending on how the user arrived.
   - `nav_gbstorage` is top-level (hamburger) but hidden by default: for users
     who enable it, back/up semantics differ from the other gallery-like
     screens (`nav_extra_gallery` is *not* top-level).
   - The gallery viewer replaces the system back with
     `galleryViewerBackCallback` (`GalleryFragment.onCreateView`): back
     closes the editor first, then the viewer, then returns to the grid — a
     third back behavior in the same app.
   - A USB reader detached while the camera view is open auto-navigates to
     `nav_gallery` (`MainActivity.registerUsbHotPlugReceiver`): a navigation
     the user did not request.
6. **Print is buried and conditional.** The print paths (collage print button
   in `GalleryFragment`, print in `MainImageDialog`, Arduino-printer modes
   `rbPrint`/`rbApe` on the raw-USB screen) are all hidden until
   `printingEnabled` is set in Settings, and single-photo printing requires
   entering the photo editor first.

## 4. Proposed shortcuts (no code yet — for the orchestrator to pick)

Priority order = expected frequency of use.

1. **"Import cartridge" shortcut on the live view.** One button next to
   `btnGbxCartLiveGallery` that stops the live view and lands on
   `nav_usbserial` with the GBxCart mode preselected (or directly opens the
   read-RAM flow). Saves 3–4 taps on the core historical flow. Implementation
   would touch `UsbSerialFragment` (coordinate with the live-view agent).
2. **"Back to gallery/live view" affordance on secondary screens.** A small
   header action on `CommunityFragment` (and optionally
   `SettingsFragment`/`PalettesFragment`) returning to where the user came
   from. Makes the 1-tap live→community trip reversible in 1 tap.
3. **Rename the drawer entry** `menu_usbserial` ("USB Serial") to something
   like "Cartridge tools / Import cartridge" — the destination is the only
   path to the cartridge features; its name should say so (text-only change).
4. **Community shortcut in the gallery.** The gallery has floating buttons for
   camera/filter/sort/tools but none for the community gallery, although
   publishing now originates there (viewer + batch publish). A
   `galleryFloatingCommunity` button would make view-after-publish 1 tap
   instead of 2.
5. **Direct print entry in the viewer.** Expose the single-photo print action
   directly on `GalleryMediaViewer`'s action row (when `printingEnabled`),
   instead of requiring edit mode (`MainImageDialog`) first.
6. **Unify up/back for gallery-like screens.** Either make `nav_extra_gallery`
   top-level like `nav_gbstorage`, or make both non-top-level, so the three
   gallery screens (gallery, extra gallery, GB Storage) behave identically.

## 5. Screen inventory (for reference)

| Destination | Fragment | Role |
|---|---|---|
| `nav_camera` (start) | `ui.usbserial.CameraFragment` | Live view home, auto-open, stop → gallery |
| `nav_usbserial` | `ui.usbserial.UsbSerialFragment` | Live view + raw-USB cartridge tools (modes, read RAM/ROM, print server, firmware) |
| `nav_gallery` | `ui.gallery.GalleryFragment` | Phone gallery grid + viewer (`GalleryMediaViewer`), multi-select batch tools |
| `nav_community` | `ui.community.CommunityFragment` | Community gallery (browse, like, own photos, delete) |
| `nav_extra_gallery` | `ui.extraGallery.ExtraGalleryFragment` | Secondary gallery (hidden unless enabled) |
| `nav_gbstorage` | `ui.gbstorage.GbStorageFragment` | GB Storage server gallery + sync settings (hidden unless enabled) |
| `nav_palettes` | `ui.palettes.PalettesFragment` | Palette management |
| `nav_frames` | `ui.frames.FramesFragment` | Frame management |
| `nav_import` | `ui.importFile.ImportFragment` | File import (`.sav`, images, JSON) |
| `nav_savmanager` | `ui.savemanager.SaveManagerFragment` | Save dump manager (browse + import photos from dumps) |
| `nav_settings` | `ui.settings.SettingsFragment` | App settings (printing, export, gbstorage, language…) |
| `nav_profile_manager` | `ui.profiles.ProfileManagerFragment` | Live-camera photo profiles (from the live-view carousel only) |
| (no destination) | `diagnostics.DiagnosticReportReview` | Diagnostic report, toolbar icon on every screen |
