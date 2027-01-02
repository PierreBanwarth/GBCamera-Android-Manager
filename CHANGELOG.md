# Changelog

## Unreleased

### Added
- **Multi-media community posts (posts v2)** (owner feedback 2026-01: "on veut pouvoir poster plusieurs photos dans un seul post", "mettre des vidéos dans un post"): the community gallery moves to posts — 1 to 6 media (PNG photos and/or mp4 live videos) plus shared credit fields. The gallery's multi-select mode now also selects **live videos** (parallel selection list, same teal overlay and check as photo tiles; the other batch tools still act on photos only) and "Publish selection" sends the whole selection as ONE post to the new `POST /api/gallery/posts` endpoint (multipart/form-data, `MultipartFormWriter` — pure, JVM-tested, fixed-length streaming so large videos never sit in memory). Client-side guards with clear messages before upload: at most 6 media per post, videos capped at 64 Mo, post total 96 Mo (server-configurable, client mirrors the defaults). Each photo publishes with its own palette credit (CSV aligned with the media parts); videos carry no palette. A single photo from the viewer publishes as a one-item post on the same endpoint, with automatic fallback to the legacy single-photo API when the collector answers 404 — old app versions and old collectors keep working identically. The selection publish falls back to the legacy sequential per-photo publish on old collectors (videos are reported as per-item failures there).
- **Community feed renders posts**: the Community screen's gallery tab loads `GET /api/gallery/posts` (paged, recent first) and shows one card per post — media in order (photos pixelated, videos with a network-extracted thumbnail and a play affordance opening an in-app `VideoView` streaming the collector's media URL), title, @pseudo, date, theme and like count — plus a post detail dialog (like, view online, share). When the collector predates the posts endpoint the app transparently falls back to the legacy photo feed, each photo rendered as a one-item post. Sharing points at the post page (`/gallery/post/<id>`); likes go to `POST /api/gallery/posts/<id>/like`.
- **My photos is post-aware**: `PublishedPhotosStore` entries now record whether the id is a post or a legacy photo (`kind`, defaulting to photo for pre-posts records); delete tries `DELETE /api/gallery/posts/<id>` first with automatic fallback to the legacy photo endpoint, and view/share use the matching page URL.
- **Batch publish from the gallery's multi-select mode** (owner feedback 2026-01, wave 1; now the legacy fallback of the posts v2 flow above): with media selected in the gallery grid, the tools popup offers "Publish selection to the community gallery". One dialog asks the shared credit fields (title, voluntary pseudo) once; telemetry `gallery_publish_batch` carries counts and the mode (post/legacy) only.
- **New photos now land in the phone's gallery** (owner feedback 2026-01): every photo captured with the live camera or imported (file import, `.sav` save manager, GB Storage download, duplicates, fusion) is also inserted into MediaStore.Images ("Pictures/GBCamera Manager") so it shows up in Google Photos and the system gallery without opening the app. Android 10+ uses the scoped-storage MediaStore insert (no permission); Android 6–9 falls back to the app-specific external Pictures folder plus a media scan (the app still holds no WRITE_EXTERNAL_STORAGE). A photo whose hash already has a mirror file is skipped instead of duplicated; panorama frames are skipped (their composite panorama already lands in the media store); failures are logged and never block the in-app save. New `PhoneGallerySync` helper, JVM-tested, telemetry `phone_gallery_photo_added`.
- **Navigation audit** (owner feedback 2026-01, documentation only): `docs/feedback/navigation-audit.md` walks the app from the live view and from the gallery, counts the taps for each major feature, lists the incoherences (cartridge import 5 taps from home, dead-end screens, duplicated entry points, three different back behaviors) and proposes prioritized shortcuts.

### Changed
- **Community feed is strictly chronological** (owner clarification 2027-01: "on veut bien pouvoir mettre des likes mais on ne veut pas les trier ou mettre en avant les top likes etc."): the sort bar (Recent / Top likes / Featured) and the client-side likes sorting are removed from the Community screen's gallery tab — the feed is exactly the server order. The like action and the passive like count stay; the legacy fallback URL keeps requesting `sort=recent`. The `community_browser_opened` telemetry drops its `sort` field.
- **Default export scale is now x10** (owner feedback 2026-01): the export dialog's default choice is the x10 chip (pre-checked, single-selection chip group; any other scale is still one tap away) and the app-level default (`export_size` preference absent) moves from 4 to 10 — the Settings spinner still overrides it per install. The rendered PNG keeps using the photo's own assigned palette (verified: the export pipeline decodes with `GbcImage.getPaletteId()`), which was the palette half of the request. Users who already picked a size in Settings keep their choice.

### Added
- Community gallery v2 — the social loop closes without accounts (owner request, social audit of 2027-01-01, `gbcamera-knowledge/docs/proposals/social-and-sharing-audit.md`): the publish dialog gains a **voluntary pseudo** (24-char cap, sanitized like the title, persisted across publishes, empty stays anonymous) and sends the photo's palette shortname as credit. The collector returns a one-time **delete token**, stored locally in the new `PublishedPhotosStore` (never logged, never in telemetry) — deleting one's own photo now needs no account. The success toast becomes a dialog with "View online" (opens the collector's per-photo share page, which previews the photo through Open Graph and redirects to the gallery site anchored at the photo) and "Share link" (system share sheet). A new **Community** destination in the drawer carries two tabs: the public gallery (recent / top likes / featured sorts, paginated grid of downloaded thumbnails with pixelated rendering and an in-memory LruCache, detail dialog with title, @pseudo, date, palette, theme tag, featured star, and a like button that uses the install id as `X-Like-Client`) and **My photos** (the user's published photos with live like counts from `GET /api/gallery/mine`, a hidden badge for moderated ones, view/share, and delete via the stored token with the destructive-style confirmation). New telemetry: `community_browser_opened`, `community_photo_liked`, `community_photo_deleted`, `community_delete_failed` — coarse facts only, never titles, pseudos or tokens. Consent text updated to mention the voluntary pseudo; strings in EN + FR (other locales fall back to English). 21 new JVM tests for the pure client helpers; the publish URL/token parsing tests grew to 19.
- Photo profile settings in telemetry: `camera_profile_created` and `camera_profile_updated` now carry the profile's full sensor settings (exposure µs, gain index, output voltage mV, edge operation/exclusive/ratio, voltage reference, zero point, output inversion, contrast, dither pattern and high-light, palette id, temporal effect mode and strength, auto and snap flags) alongside id/name/builtin — numeric indexes and flags only, consistent with the privacy contract (documented in the collector's TELEMETRY_COLLECTOR.md § "Profile settings payload"). `camera_profile_applied` stays usage-only (it fires hundreds of times per install) and `camera_profile_deleted` sends no settings. Motivation: a field power user iterated 41 profile updates through weather-named profiles and the settings themselves were invisible to telemetry.

### Fixed
- **Videos can finally be published to the community gallery** (owner on 1.9.7-beta.5: "je ne peux toujours pas envoyer de vidéos") — the posts v2 wiring was complete end-to-end (selection list, one-post builder, `POST /api/gallery/posts`, guards), but the entry gesture was broken: a live-video tile in the grid owns its own click listener (`UnifiedGalleryAdapter` → `onVideoClick`, needed because a clickable AbsListView child swallows the GridView's item events), so the GridView's `onItemLongClick` never fired for videos. Long-pressing a video therefore behaved like a delayed tap — it opened the media viewer instead of entering multi-select — and a video could never join a selection unless the owner had already long-pressed a photo first; a video-only selection was impossible, so "Publish selection" stayed hidden. The video tile row now also owns its long-press (`onVideoLongClick` → same `toggleVideoSelection` as photo tiles): long-pressing a video enters/extends the multi-select, video-only and mixed selections reach the existing one-post publish path unchanged, and the release after the long-press no longer opens the viewer. New JVM tests pin the video-only and mixed selection → builder → post steps.
- **A live video publishes from the media viewer too**: the viewer's publish button was deliberately hidden for videos; since the posts API takes a one-video post it is now shown for videos and publishes through the same `GalleryBatchPublisher` selection flow (pre-upload size guard, one post, clear failure message; an old collector that answers 404 reports that it does not support videos instead of silently failing).
- **Posts published from the grid are recorded in "My photos"**: the multi-select publish dropped the one-time delete token, so a post published from the grid could never be deleted (or opened) from the "My photos" tab; like the single-photo path it now stores the post id, title, pseudo and delete token in `PublishedPhotosStore` (kind "post").
- Custom photo profiles now survive a settings backup/restore: the "LiveCameraProfiles" preferences file (the user's custom scene profiles, GBCP1 lines — a field power user iterated 41 profile updates) was missing from the backup's file list, so a restore or a phone migration silently dropped every custom profile. The restore also tolerates the group's absence in backups made by older versions instead of failing.

### Changed (live view, owner's field feedback)
- The on-screen "Frame + number" counter is gone from the live status line (owner: it served no purpose); the capture FPS and the automatic-adjustment messages remain.
- Live settings sheet rework (owner's menu): "Restore defaults" moved to the bottom, below every control it resets, and the two dead dropdown lists that sat above it were removed. They were the settings-sheet duplicates of the "Dither" and "Edge" spinners: both reused the ids of the working top-bar selectors, so `findViewById` bound the top-bar ones and the sheet copies never received an adapter — they rendered empty and did nothing. The sheet keeps: copy journal, automatic adjustment, temporal effect submenu, exposure snap, exposure / gain / output voltage / contrast sliders, selfie sensitivity (phone-camera source only), bright-light dither, restore defaults. The working dither and edge selectors stay in the top options row.
- Explicit top-bar labels (owner request): "Dither" → "Dithering pattern" ("Tramage d'image"), "Edge" → "Edge detection" ("Détection de contours"), and every dropdown entry now names its category ("Standard dither" / "Trame standard", "Horizontal edges" / "Contours horizontaux"…, EN + FR). The two top-bar spinners were widened so the explicit entries fit.
- Persistent exposure slider (owner request): an exposure slider always visible in the live view, between the Photo/Video/Panorama selector and the shortcut buttons row. It mirrors the settings-sheet exposure seekbar (both follow the gb-photo snap checkbox, both disable while automatic adjustment runs, both refresh every frame while auto is on), so the exposure can be tuned without opening the settings.
- The gallery button in the shutter row now shows the last photo's thumbnail from the moment the live view opens: on a fresh app start the in-memory gallery list is still empty (it is populated by the gallery screen), so the thumbnail loader now falls back to the image database when the list is empty instead of falling back to the generic icon.
- New Community button in the shutter row, between the gallery button and the capture button (owner request): opens the existing community screen. People glyph (Material "groups") instead of the publish/upload arrow the owner found unreadable; the drawer's Community entry keeps its own icon.
- The self-timer quick control is now a clock icon readable at a glance (owner request): crossed clock when off, clock with the duration drawn on its face (7-segment "3"/"10", pixel style) and amber tint when armed, with a toast confirming the chosen duration on each tap.
- Second field round on the beta (owner, 1.9.7-beta.5): the persistent exposure slider is now completely HIDDEN while automatic adjustment runs (it used to stay visible but greyed out) and comes back the moment auto is turned off, on every path that toggles auto (checkbox, quick button, profile apply, restore defaults). The settings sheet loses the "Copy journal" button (the diagnostics copy stays available through the failure-path button) and follows the owner's canonical order: automatic adjustment, exposure group (+ gb-photo snap), Gain, Output voltage, Contrast, Selfie sensitivity, Temporal effect, Bright-light trame, Restore defaults. The shutter row is rebalanced: the capture button is exactly centered (equal-weight left/right groups), gallery and community are evenly distributed in the left group, and the selfie button keeps its exact position, in portrait and landscape.

## v1.9.6.1 - 2026-12-31

### Added
- Community gallery publish (owner request, anonymous by design): a new Publish action in the gallery photo viewer sends the photo to the community gallery on the collector (`POST /api/gallery/photos`), where it appears on a public web page (static GitHub Pages gallery, mosaic and feed views). The dialog takes an optional title (60-char cap, sanitized client and server side) and shows an explicit consent text: anonymous, no account, no username — only the photo, its optional title, and a salted hash of the install id for rate limiting. The photo is rendered through the standard PNG export pipeline at 4x with no metadata comment. Publishing uses the same ingest token and host as telemetry (no new permission, no new dependency); telemetry gains `gallery_publish_opened` and `gallery_photo_published` (success flag, byte count, has-title — never the title text). Publication is immediate; the owner deletes anything inappropriate from the collector's admin gallery page.

### Added
- Cartridge-missing guidance and session rescue (telemetry-driven, 2026-12-29 data): a "No Game Boy Camera cartridge detected" failure now shows a dedicated actionable message (check insertion and contacts) instead of the protocol-level wording, and after two consecutive cartridge-check failures the live view offers a one-tap "Use phone camera instead" button — same path as the source picker, tagged `fallback_from: cartridge_check_failed` in `live_source_selected`. A field user retried nine times in three minutes with the old message and abandoned the hardware path without a single sensor photo.
- Photo profile in `photo_captured` telemetry: the active profile name (60-char cap, like other user-defined ids) now rides the payload, tying the frame analysis to the settings that produced the photo — the study of the 2026-12-31 export could not tell which profile shot which photo.

### Added
- Insta360 Flow gimbal control (owner request, verified on hardware 2026-12-29 on a Fairphone 5 / Android 15 with a Flow 2 in system-Bluetooth mode): with the new opt-in setting "Insta360 Flow shutter and zoom wheel" (Settings > Live camera), the gimbal's Shutter runs the same action as the on-screen shutter — photo, video start/stop, panorama toggle depending on the capture mode — the zoom wheel steps the phone-camera zoom through an animated ramp (the low-frame-rate preview reads far smoother than one jump per detent; the target is clamped and persisted like the pinch gesture), and the gimbal's unmapped button — identified by its hardware-verified scan code 241, probably the Trigger — flips the capture mode between photo and video (panorama keeps its own flow). Commands are filtered to the gimbal's input device (the phone's own volume rocker is untouched), active only on the live camera screen with the live view running, and logged as `gimbal_command` telemetry. Other gimbal controls (joystick, C, switch, trigger combos) never reach Android in this mode. No Bluetooth permission, no dependency.
- Gimbal input diagnostic (Insta360 Flow 2 compatibility test, owner request): a new "Gimbal input diagnostic" entry in Settings > Diagnostics opens a screen that lists Android input devices and, while its test mode runs, logs every key and generic motion event reaching the app (keycode, scan code, action, device, source, candidate/unknown classification) to the screen and Logcat (`GimbalDiag` tag), consuming them so a gimbal button can never trigger navigation or capture during the test. The screen ships in every build (the owner's beta-channel update routine only produces release builds) and is inert until the test mode is explicitly started; when it is off the app behaves exactly as before. Full background, test procedure and mapping plan: `docs/knowledge/GIMBAL_FLOW2.md`. No Bluetooth permission, no dependency, no change to the existing capture paths.

## v1.9.5.1 - 2026-12-19

### Fixed
- Live camera (phone camera source): a phone camera that dies mid-session no longer freezes the preview forever on its last frame, with no error and no way out except killing the app. The simulator now detects a stalled camera (no frame delivered for 3 s, or a Camera2 device/session error) and fails the capture loudly: the live loop reports the error, the retry button appears, and the failure reaches the `live_camera_failed` telemetry (field data: an entire afternoon of frozen monochrome sessions on a Fairphone FP4 with zero failure events). Root cause: `SimulatedReader` silently swallowed frame-source errors and kept re-serving the last frame. The stall threshold is conservative — the darkest manual exposure still produces a frame every 250 ms and torch/lens auto-exposure convergence stays under a second.

## v1.9.5 - 2026-12-19

### Changed
- New launcher icon: the four Game Boy grayscale tones as rounded quadrants, with a thin lens-ring overlay whose four arcs each carry the color of the opposite quadrant (a lens inverts the image). The adaptive icon keeps the ring inside the launcher's safe zone; legacy (pre-Android 8) icons render the same rounded-square design (the round variant uses the same art).

### Added
- Magnetic scene-profile selector at the top of the live view (owner's field-tested UX decision): a fine strip above the preview lists the photo profiles by name only — built-ins first, then the saved customs — and snaps to the center item, highlighted with the accent color and a slight scale. Nothing applies while the strip moves; only the settle of the magnetic snap applies the profile through the same path as before (persistence, live application, `camera_profile_applied` telemetry, photo tagging). A tap on an off-center item recentres it; the strip's trailing pencil opens the new profile manager page. This honestly replaces the "Profiles" quick-control button and its dialog, and the "Save as profile" button of the settings sheet (creation moved to the manager page).
- Profile manager page (new destination, opened from the selector's pencil): the profile detail and editing moved out of the live view. Built-ins are listed with a "built-in" badge and a "Duplicate" action (they stay non-editable constants); customs carry "Edit", "Rename" and "Delete" (with confirmation), and each entry shows the compact settings summary that used to live in the picker dialog. "New profile from current settings" snapshots the persisted sensor settings and the current palette; unlike the removed "Save as profile" flow it does not capture the live temporal effect or the advanced sensor fields (edge exclusive and ratio, voltage reference, zero point, output inversion), which start from the model's defaults. The editor exposes every field of the profile with the model's bounds: exposure in microseconds on a logarithmic slider, gain with the calibrated dB labels, voltage output in 32 mV steps, edge operation (with a note that Horizontal mode is broken on the tested hardware), edge exclusive and ratio, voltage reference, zero point, output inversion, contrast, dither pattern and high-light mode, palette (the existing palette carousel), temporal effect mode and strength, auto and snap. Validation goes through the profile constructor with a clear in-place error. Telemetry gains `camera_profile_created` / `camera_profile_updated` / `camera_profile_deleted` (payload id/name/builtin, same pattern as the applied event).

### Added
- Four built-in scene profiles in the photo-profile selector: Neutral (the factory default settings, auto exposure on) plus Indoor, Bright and Dark, three presets calibrated on real photos by the internal preset-calibration harness. The calibrated presets keep the manual exposure their calibration dictates (auto off — the Auto toggle stays next to them to re-enable it) and, like Neutral, follow the current palette, so applying one changes only the sensor settings. Their values ship as GBCP1 lines decoded by the same code path as saved profiles, were validated against the sensor bounds and on the simulated source first, and field validation on real hardware is still in progress. Display names are localized (English, French, Spanish, German, Brazilian Portuguese, Catalan) while the selection keeps stable ids across language changes.
- Photo scene profiles: a quick-control "Profiles" button opens a selector of reusable setting bundles (sensor settings, palette, temporal effect, auto exposure). Applying a profile updates the live camera at once; "Save as profile" in the settings sheet snapshots the current settings under a chosen name. One built-in profile ships (Neutral, the factory default settings); photos taken with a profile selected carry its name in their metadata, which shows in the exported Exif UserComment.
- Spot metering circle: the live preview gains a fixed-size circle, centered until dragged with a thumb. Once moved, the auto exposure meters only the zone under the circle so that zone keeps its detail; untouched, the default whole-frame lighting is unchanged. Double-tap the circle to recentre and return to the default. The windowed measurement is smoothed over a few frames with noise-scaled wake thresholds, so a stable zone settles instead of hunting.
- Pinch to zoom on the live preview (phone camera source): the zoom applies to the phone sensor, survives exposure and torch changes, shows a ratio badge while pinching, and persists across sessions. Double-tap outside the circle resets to 1x. A real Game Boy Camera sensor keeps a fixed lens, so the gesture is a no-op there.
- Palette search: the image editor gains a search box above the palette carousel, filtering by name or id live, and the palette cards now display the palette name under the swatch.
- Selfie sensitivity: the live camera settings sheet gains a front-camera sensitivity slider (shown only for the phone camera source), because the front module does not always follow the half-of-the-back assumption — selfies can come out consistently darker or brighter than back shots on some devices. The value applies live and resets with the default preset.

### Changed
- Live camera quick controls reordered by measured usage (telemetry ranking of the live-screen interactions): palette, auto exposure, torch and settings now lead the row — visible without scrolling on a 1080 px-wide screen — followed by self-timer and framing grid; stop stays at the far end, away from the shutter. The lens flip stays where it was (shutter row); its handler was simply extracted to a single method. (The profiles button this entry added to the row has since been replaced by the magnetic scene selector above the preview — see the Added entries above.)

### Fixed
- Live camera telemetry only: photo and panorama frame statistics were computed with the pre-v1.8.1 polarity for the phone camera source (bright assumed at tone 3), so the mean/standard deviation/band values of simulated-source photos were inverted in the collected data. Every live source has emitted the Game Boy convention (tone 0 = bright) since the v1.8.1 negative-render fix; the analysis now uses it. Rendering and saved photos are untouched.
- Live auto exposure: a failed discovery probe used to snap the whole probe distance back in a single frame — a visible brightness jump each time the controller settled. The return is now capped to a quarter stop per frame and settles on arrival; acquisition speed is unchanged.
- Live auto exposure no longer strobes in strongly bimodal scenes (dark room with bright screens and a white desk, measured on a real session: frames clipping back and forth, a quarter of the saved photos single-tone). The slope model promised entropy gains the real frame never delivered, so the walk inverted direction every frame; it now records its best point and, after 8 fruitless model steps, returns there and freezes (regular anti-flicker snap kept). Healthy walks are untouched: their worst measured stall is 6 steps.

## v1.9.4.1 - 2026-12-18

### Fixed
- Changing a photo's palette (or frame/inversion) in the gallery viewer now shows in the grid immediately on return, instead of only after an app restart: the rotated-thumbnail cache is invalidated when an image is saved, and returning from the viewer re-renders the grid.

### Changed
- Queued telemetry events are flushed at app launch too (not only when the app goes to the background), so a short visit still sends the pending events — updates are frequent and the collected data matters for tuning.
- The in-app update check now runs at every app launch (at most once an hour) instead of once a day, so a freshly announced release is offered the same day to users who open the app, not the next day.
- A telemetry flush left pending by an older app version is replaced with the current network constraint (REPLACE instead of KEEP), so a user who upgraded from the Wi-Fi-only build gets their queued events out over mobile data instead of the stale pending job waiting for Wi-Fi forever.

## v1.9.4 - 2026-12-18

### Fixed
- Gallery crash reported by an external user: opening the gallery could crash with `IndexOutOfBoundsException` as soon as the first thumbnails finished loading, because a thumbnail callback whose photo had disappeared from the rebuilt timeline (filtered out or hidden as a panorama source) was applied with its stale position into the shorter photo list — the grid died before any thumbnail showed, leaving black squares. The callback is now dropped when its media is gone, and the adapter guards its bounds.
- The in-app update detector now understands four-segment hotfix versions (1.9.3.1), so a hotfix release is correctly offered to users running the base version.
- Telemetry events now flush over any network connection, not only Wi-Fi: users who are rarely on Wi-Fi (a reported case queued events that never left the phone) now send their batched events over mobile data too — a few KB per day at most, still opt-in only.

## v1.9.3 - 2026-12-18

### Added
- In-app update detection for sideloaded copies: once a day the app checks the latest GitHub release and offers it in a dialog (download opens the signed APK in the browser; nothing is downloaded silently). Store-installed copies (Google Play, F-Droid) skip the check automatically, since those channels manage updates themselves.

## v1.9.2 - 2026-12-17

### Added
- Opt-in anonymous usage telemetry. On first launch a consent dialog explains what would be sent (reader models with firmware version and PCB revision, live camera success/failure with the failing step, crashes, app version — never photos or personal data); nothing is collected unless the user accepts. Events queue locally and are flushed in batches over Wi-Fi to the developer's collector server (the same server as the diagnostic report upload, see `server/`). A Settings section ("Anonymous statistics") lets the user turn it off, see how many events are waiting, and regenerate the random install identifier; turning it off wipes the pending queue. The consent dialog and Settings exist in English and French.
- The diagnostic report can now be sent directly to a collector server instead of email: the review dialog gains a "Send to server" button (next to the existing email flow, which is unchanged). The upload targets the self-hosted telemetry collector added under `server/` (FastAPI + SQLite, token-gated, rate-limited, with a password-protected admin area to browse received reports — deployment instructions in `server/README.md`).
- The diagnostic report now carries the telemetry install ID (when telemetry is enabled), so received reports can be correlated with the photo/crash events of the same install on the collector; per-lens camera sensor exposure bounds are also reported, which documents the clamps that bound the phone-side exposure on each device model.
- Photo telemetry reports which lens took each shot ("lens": front/back) and the phone exposure actually integrated, so the collector can estimate the phone/Game Boy sensor sensitivity ratio per device model and lens (the app assumes 8.0 back / 4.0 front); the app also gained the internal hook to apply a measured per-model ratio override in a future release.

### Fixed
- Panorama reliability: a capture issued just before cancelling or finishing a session can no longer arm the camera into a dead session; a mid-capture pause no longer leaves inconsistent state; error paths that could leave the shutter disabled forever now release it; late sensor callbacks after closing the panorama controller are ignored; the video recording flag resets when the live camera recording instance is dropped. The app constants still hold placeholder values; the real URL and token will be set once the server is deployed.

## v1.8.1 - 2026-12-16

### Fixed
- The phone-camera live view (the simulated Game Boy Camera source used when no reader is connected) rendered as a negative: the simulated frames encoded brightness with the tone polarity inverted relative to the Game Boy convention (tone 0 = white) that the preview, the gallery and every other consumer use. The encoder now emits the Game Boy convention, so the live preview and the photos saved from that mode display correctly. (Bug present since the simulated source was introduced in v1.8.0; spotted by the owner on device.)

### Changed
- Redesigned the image share/export dialog: the PNG/TXT radio buttons became two segmented Material buttons labelled with the bare format names (PNG / TXT), and the ten export-size buttons (whose "10x" pill overflowed its bubble and broke the row alignment) became Material chips that size themselves to their content and flow across lines — no overflow in any locale or density. Tapping a size still exports immediately. The dialog title and size prompt were also translated (they previously stayed in English in every language: French, Spanish, German, Catalan, Brazilian Portuguese now have them).
- The loading overlay (gallery page loads, exports, paperize) is now a floating rounded Material 3 card: a circular progress indicator and the message sit on a `colorSurface` pill (28 dp corners, elevation) instead of a bare spinner and text on a fully transparent window, so the message stays readable over any content and follows the day/night theme.
- Rounded gallery tiles with touch feedback: photo, video and panorama thumbnails in the gallery now sit on cards with 10 dp rounded corners and a ripple press effect, instead of sharp square tiles. The programmatic tile backgrounds (theme color for plain photos, favourite/super-favourite colors, night-mode white/dark in multi-selection) now go through the card background so the rounding survives; the same rounded cells apply to the import grid, the Gb Storage grid and the delete dialog grid.
- The live-view capture button now gives tactile press feedback: the ring shutter gently sinks to 88% of its size while pressed and springs back on release (a state list animator, no code changes to the capture logic).
- The tag editor shows flow chips instead of stacked checkboxes: in the single- and multi-image tag dialogs the tags now wrap as Material chips (checkmark = the tag will be saved) instead of one full-width checkbox per line, which made long tag lists eat the whole dialog. Chip extends the checkbox widget, so the edit/save logic is byte-for-byte unchanged.
- The paperize dialog color picker got a modern look: the seven paper colors are now rounded swatch cards with pill-shaped color chips inside (a subtle border in the unselected state, the teal highlight as a rounded card instead of a raw square), and the custom color chip keeps its pill shape when the picked color changes.
- The active capture mode (PHOTO / VIDÉO / PANORAMIQUE) now sits on a translucent amber pill in addition to the amber label, like modern camera apps; the pill follows mode taps and swipes under the live preview.
- The press feedback of the capture button now applies to every live view control: the quick-control round buttons (reader picker, palette, auto exposure, framing grid, settings, flash, stop, camera flip) and the gallery thumbnail sink to 88% while pressed and spring back on release, like the shutter.
- Camera-app capture flash: taking a photo in the live view blinks a short white flash over the preview, like a real shutter. Photo mode only (video start/stop and panorama frames stay quiet).
- The photo capture also gives a short haptic click on the shutter (through the system haptic feedback, so it respects the phone's touch settings).
- The gallery session separators are now labels between two fading rules (the date groups read like "——— 15 déc. ———") instead of a bare centered line of text.
- Destructive confirmations show their confirm button in red: every delete confirmation (gallery photos/media, multi-image delete, extra gallery, frames, palettes, SAV manager) applies a theme overlay that paints the confirm button with the Material error color, so "Delete" reads as destructive while every other dialog keeps its default buttons.
- The Settings export section matches the export dialog now: the PNG/TXT radio buttons became the same segmented Material buttons labelled PNG / TXT (the PNG size spinner enables only on PNG, as before).
- The mini-image strips (multi-image share dialog and image editor) now show rounded thumbnails: the small copies of the selected images get 10 dp rounded corners, and the colored highlight behind the current or favourite thumbnail (teal selection, star/favourite) is rounded to the same pill, instead of sharp square tiles.
- The large preview photo in the image dialogs is rounded too: the single-image editor, the multi-image editor and the zoomable single-image tag dialog show the big photo with 10 dp rounded corners (the favourite/star highlight behind it becomes a rounded card), matching the rounded gallery tiles and mini strips. The inline editor over the fullscreen viewer keeps its preview untouched.
- The mini-image strip background in the multi-image editor became a rounded pill: the light gray band behind the thumbnails has 10 dp rounded corners now, instead of a square band edge to edge.
- The image editor buttons (print, rotate, save, share, paperize, palette/frame) now sink to 88% while pressed and spring back on release, the same press feedback as the live view controls.
- The icon-only toggles of the image editor (crop, invert palette, keep frame) now show a translucent rounded pill behind the icon while active: their icons do not change with the state, so before this the toggles looked identical whether on or off.
- The tag editor section selector became segmented buttons: the "Edit tags" / "Misc" radio buttons of the single- and multi-image tag dialogs are now a MaterialButtonToggleGroup with outlined buttons, matching the export dialog and Settings. The collapsible behavior is unchanged (tapping the active button still collapses its section).
- The frame cards joined the rounded look: the frames grid (frames screen and the editor's frame picker) moves from 4 dp corners with a heavy 4 dp shadow to 10 dp corners with a light 1 dp elevation, and the palette cards get the same 10 dp corners, so all grids now share the gallery's rounded card style.

## v1.8.0 - 2026-12-15

### Changed
- Clean cold start on the live view: with no USB reader plugged in the live view goes straight to the simulated phone camera — the reader connection attempt and its log lines are skipped entirely — and arrivals that auto-open the live view render the camera screen from the very first frame, so the raw reader interface never flashes. The auto-open also waits for the startup data loading now: starting during the load aborted for lack of palettes and dropped the app on the reader interface (the race only showed on a true cold start, which is also why it looked inconsistent).
- Rotation-aware landscape columns: the two landscape angles are no longer treated the same — a 180-degree flip (which is not a configuration change) is caught through a display listener, and the side columns swap so the arrangement stays put relative to the device: the shutter and quick-actions column always faces the navigation-bar edge (the USB-C side, where the reader cable comes out) and the options column stays next to the top edge of the screen. In the preferred hold (rotation 270) the order reads shutter, quick actions, live view, USB options from the nav-bar side; the flipped hold mirrors it back.
- Landscape polish: the left options column now lays its controls out in pairs (the USB status dot sits next to the reader icon, the dither icon next to its selector, the edge icon next to its selector) instead of one item per row, and the shutter row stacks vertically at the bottom of the right column — gallery thumbnail, ring shutter and selfie flip pile up. The framing-grid button joins the quick-controls row (palette, auto, grid, settings, flash, stop), leaving the options strip to source and render selectors.
- Camera-app look for the live view: a mode selector `PHOTO • VIDÉO • PANORAMIQUE` in white capitals with dot separators sits right under the preview, the active mode highlighted in amber (tap or swipe). The capture button grows to a large ring shutter, the gallery shortcut becomes a round thumbnail on the left of the shutter row and the camera-flip button sits on its right. The separate panorama toggle button is gone — starting/cancelling a panorama goes through the Panorama mode of the selector (the capture button starts the session, captures frames while it runs); the quick-controls row keeps palette, auto exposure, settings and flash, and the stop button.
- Simplified live capture into a single adaptive capture button: a sliding Photo / Video / Panorama selector now sits under the preview (tap a mode or swipe horizontally over it). The one shutter button adapts to the selected mode — the photo shutter as-is, the red video button that becomes a square stop button while recording, and the panorama capture (starting the session when inactive, capturing a frame while it runs). The separate video button is gone, freeing space in the shutter row. The video options "Record sound" and "Archive raw frames" moved from the live settings sheet into the app Settings screen (same preferences, existing values are kept).
- Real landscape orientation everywhere: the app no longer locks phones to portrait. With the system rotation enabled the whole app turns — gallery, menus, settings and the live view — and a turn never recreates the activity (`MainActivity` handles the orientation config changes itself), so the USB stream, the live camera, the recordings and the panorama sessions survive every rotation. The simulated phone camera now uses the standard camera math — the baked frame rotation follows the display rotation — which replaces the earlier gravity-quadrant correction (itself a replacement of the gyro/accelerometer fusion, which double-counted every real rotation and made landscape shots come out upside down); the viewfinder reads upright in every orientation and the saved photos, videos and panorama frames come out upright too, fixing the historical sideways (and upside-down) landscape live view and the rotated saved shots. All the earlier image-rotation workarounds are gone — the gravity-quadrant correction, the gyro/accelerometer fusion (which double-counted every real rotation and made landscape shots come out upside down) and the `Phone camera frame rotation` dial: in landscape the baked rotation is 0, the frame passes through exactly as the sensor delivers it, and the view turns through the layout instead of through baked pixels. The live view keeps its classic portrait layout (options strip on top, preview in the middle, quick controls and shutter rows at the bottom) and simply slides it sideways in landscape: the same views re-parent into side columns with no re-inflation — options on the left, preview in the center, buttons on the right (the buttons mirror the two portrait rows as two separate columns — the quick controls column scrolls, and the gallery/photo/video shutters stand in their own column pinned to the bottom, always visible; the palette carousel overlays the bottom edge of the preview, and the settings sheet becomes its own column between the preview and the shutter buttons instead of covering the image). The turn never re-creates the view, so the stream, the listeners and the state all survive. The sensor-driven viewfinder rotation is gone entirely, removed to see the raw behaviour: the `Viewfinder orientation` settings panel (six algorithms), the fixed-offset dial, the orientation controller (`LiveCameraOrientationController`, `ViewfinderOrientation`), the live telemetry readout and the preview/grid rotation code are all deleted — the reader's preview and the framing grid now always draw the frames exactly as the cartridge delivers them, in every orientation, and the status line shows the plain progress again. The phone camera keeps only the standard camera math, taken straight from the display — with its front-lens case now correct: the mirrored front module ADDS the display rotation instead of subtracting it, so the front-camera landscape preview is upright instead of upside down (the back lens keeps the classic subtraction). Unit-tested (`PhoneCameraSimulatorTest`).
- Reopening the app now lands on the live view again: the live camera stops on every backgrounding (home, screen off) and nothing restarted it on the way back, so relaunching the app showed the stopped reader screen. Every activity resume after a stop now re-opens the live view like every arrival does — on the reader when one is connected, on the phone camera when nothing is plugged in. A live view closed by the user still stays closed while the user remains on the same screen without leaving the app.
- Every arrival on the camera screen now lands on the live view, including the USB Serial menu entry: `nav_usbserial` auto-opens the live camera exactly like `nav_camera` does (owner's rule: the stopped reader screen is never an arrival state). On the USB Serial screen only the live camera starts, so closing it brings the classic mode selector (GBxCart, PicNRec, Pico GB Serial, Arduino printer) back; on the camera destination the stop button returns to the gallery as before. A live view closed by the user stays closed while remaining on the same screen and starts again on the next arrival. The debug firmware flash (`gbcam.action firmware`) keeps its explicit opt-out, and the firmware path no longer races the auto-started live view on the camera destination.
- Fixed viewfinder offset and self-documenting live view: a new `Fixed offset` row (0/90/180/270 degrees, persisted) in the Viewfinder orientation settings adds constant quarter turns on top of the selected algorithm — the mounting reference of the cartridge in the grip, which the app cannot sense, is dialed there instead of being unfixable (under the portrait lock every display mode computed 0, so no existing mode could rotate the picture by a constant). The live status line now appends the orientation telemetry (`Viewfinder: ALGORITHM deg off=N q=G`; the accelerometer is now always listened to so the pose readout exists even in display modes), the framing grid gains a small always-on triangle that turns with the picture and marks its top edge while the rule-of-thirds lines still toggle, and the logged `Viewfinder` lines and the settings readout include the offset. Unit-tested (`ViewfinderOrientationTest`).
- Viewfinder orientation defaults to a new `Auto` mode (live camera settings, Viewfinder orientation section): the picture stays glued to the screen while the phone turns — only the interface rotation is cancelled (`Display -90`, a no-op on the portrait-locked phone where `Display.getRotation()` stays 0), exactly like the Game Boy Camera's own screen when the reader travels with the phone in the same hands. This replaces both the gravity-anchored default (the picture counter-rotated against a reader travelling with the phone, visibly spinning the wrong way with ±90-degree world offsets between grips — the reported landscape flips) and the interim constant `Display +90`. The gravity modes remain manual choices for the opposite grip, a reader left still while only the phone turns (`Accelerometer - display` anchors the picture to it, `Accelerometer, raw tilt only` follows the tilt, plus `Display +90`, `Display -90` and `None`); the app cannot sense the cartridge, so the grip choice stays with the user. The applied rotation is now logged on every change (algorithm, raw display/gravity/quadrant inputs, chosen degrees, selection name) so on-device behaviour correlates with the app log, and the settings readout prefixes the resolved line with `auto:`. Unit-tested (`ViewfinderOrientationTest`).
- Auto exposure rewritten as a model-predictive tone-balance controller: instead of hill-climbing the live entropy (multiplicative strides, direction reversals, oscillation around the peak — visible strobing), the controller estimates the local slopes of the cumulative tone fractions against log2(exposure) from the frames where the exposure actually moved, ages them by the distance travelled, projects each candidate step of a bounded ladder (about x1.04-x1.25) into a predicted histogram and applies the step with the best predicted entropy gain. Steps below a perceptibility deadband hold instead of moving, an entropy >= 0.85 frame or three quiet frames freeze the exposure (snapped once to a 50 Hz half-period multiple at freeze), waking requires three frames at least 0.12 below the settle entropy, and two kinds of bounded discovery probes (empty tone beside a credible slope; settle-time excursion while the histogram is still poor) walk past saddles and convex plateaus the linear model cannot see, undoing exactly when they find nothing. The simulated phone source also snaps the real sensor exposure it drives to 10 ms multiples so mains lighting does not pulse at a fixed pose. Unit-tested (convergence without overshoot, frozen hold under sensor noise, narrow-band and inverted-polarity scenes).
- The live camera is now the app's home screen: `nav_camera` is the navigation graph's start destination instead of a redirect from the gallery, so a launcher start lands directly on the viewfinder (reader capture, or the phone camera as simulated source) and the back gesture leaves the app from it. The gallery stays reachable from the viewfinder, the FAB loop and the side menu; USB-attach and file-open entry points replace the start-destination camera instance instead of stacking a second one (`shouldAutoOpen` and the launch-redirect flag were removed as redundant).
- A fresh launcher start now always opens the live camera instead of requiring a connected reader: with a candidate reader plugged in it captures from the cartridge, otherwise the phone camera takes over as the simulated source after its usual toast. The gallery stays reachable from the viewfinder, the FAB loop and the side menu.
- Temporal preview effects (smooth transitions, temporal trail) no longer persist between live sessions: every session starts on the untouched current frame, so ghosting or fading can never appear by surprise from a leftover preference (the device had been running TRAIL across sessions, which blended the last three captures and left visible trails at 15 fps). The effect can still be enabled from Settings for the session; only the trail strength persists.
- The live viewfinder is now device-locked instead of staying upright: the simulated phone-camera source bakes one fixed portrait-reference rotation into its frames (the scene turns inside the frame as the phone turns, like the sensor bolted to a real Game Boy Camera), and the preview content rotation only cancels the display's own rotation (display listener, no accelerometer). The picture keeps its correct 8:7 mapping in any interface orientation, and photos and recordings always save portrait-reference frames, as if captured in the portrait grip.
- The temporal trail preview effect now only blends captures taken within 300 ms of the newest frame instead of blindly averaging the last three captures: at long exposures the capture rate falls to a frame per second or more, so the three-frame window spanned several seconds of wall time and anything moving left a multi-second ghost in the live preview (the device was running TRAIL at 50 % with a ~1.05 s auto exposure, the newest frame weighed only 75 %). Past the window the trail becomes a no-op and the preview shows the newest capture unchanged; at high frame rates the effect is unchanged. Unit-tested (`slowCapturesAreNotBlended`, age window boundary).
- Live video keyframes now follow real time: the hardware encoder was declared 15 fps while the capture runs at roughly 2-8 fps, and Qualcomm encoders schedule their keyframes every declared-fps x interval frames — one keyframe every ~4 s at 4 fps, during which the P frames drifted off the four palette colors and flat pixel-art areas boiled (measured on device: only ~60-70 % of decoded pixels stayed on the palette colors). The encoder now receives the measured capture fps (fed by the live loop) and declares it, giving one keyframe per second of video; forced sync-frame requests are kept for encoders that honor them. Measured after the fix: ~85-90 % of decoded pixels on the palette colors and keyframes every ~1 s.
- Auto exposure adapts gently while a video recording is open: every captured frame is baked into the MP4, so during adaptation the exposure walk is capped at x1.15 per frame (a visible gentle ramp instead of a strobe), the gain moves at most one index per signal, and the calm gain ratchet pauses; the live status line appends "adaptation" whenever the walk is awake so the user can tell transition hunting from scene motion.
- Auto exposure rewritten as a tone-balance controller: instead of metering a target brightness (central tiles, target 80, clipping checks, gain bands), it hill-climbs the Shannon entropy of the whole-frame 4-tone histogram so the picture keeps as many different tones on screen as possible, in both tone polarities (real sensor tone 0 = white, simulated bright luma = tone 3). The walk freezes as soon as the histogram is rich (entropy 0.85+), a real peak is approached or a dithered plateau holds, and wakes again only after four consecutive frames at least 0.15 below the settle entropy, so dither noise never restarts the walk and the exposure stops flickering (observed on device: the first iteration ping-ponged around the entropy peak and strobed at 4 FPS; the settled controller now holds one exposure across scene and camera switches). The gain is no longer inferred from the exposure value: blind frames blocked at a register bound signal it (all-bright at any bound means gain down; all-dark only at the upper bound means gain up — at the lower bound it is indistinguishable from an over-gained bright scene), and a settled hold at a short exposure ratchets the gain down towards the 20 dB calibration value, raising the exposure by the exact inverse ratio of the M64282FP gain table so the captured light stays constant (validated on device: both cameras settle frozen, the gain descends from 57.5 to 20 dB).
- Default camera preset raised from the 256 µs hardware minimum to 65.5 ms at the 20 dB calibration gain (the same registers the auto exposure starts from). The old default was unusable indoors and forced every fresh session and "Restore default camera settings" to start near black; Auto, which continues from the current sensor values, now also starts from a usable point. The "applied" toast no longer hardcodes the value; the clock-count unit test now pins the reference registers explicitly.\r\n
- Simulated source: the front camera now assumes a sensor-sensitivity ratio of 4 instead of 8 (about one stop less signal than the back camera, whose smaller-sensor/slower-lens front modules overestimate brightness at long exposures — observed on device: 1 s of requested Game Boy exposure still rendered dark on the selfie camera). The ratio feeds both the optical phone exposure (1 s of Game Boy exposure now integrates the full 250 ms optically on the front camera instead of 125 ms) and the encoder's brightness compensation, selected per lens facing in `PhoneCameraSimulator`. Same calibration caveat as the back-camera ratio.\r\n
- Auto exposure gain assist: the FlashGBX-style controller only drives the exposure register while the sensor gain stayed pinned at the calibration index (4, 20 dB), so in a dim scene it pinned the exposure at its ceiling and the image stayed dark even though the M64282FP offers 37.5 dB more gain (observed on device: a dark scene sat at mean 250.9 for 7 minutes at maximum exposure). The controller now turns the gain up like a Game Boy Camera operator would: two indices per frame while the wanted exposure still exceeds 300 ms, one index back down per frame once 80 ms is plenty, floored at the calibration index. The 300/80 ms gap is wider than any single gain step (3 dB, x1.41) so the loop cannot oscillate; normal and bright scenes keep the FlashGBX behaviour at gain 4. Unit-tested (`assistedGainIndex`).
- The simulated-source (and hardware) brightness compensation now follows the real M64282FP gain table instead of the fake `1 + register x 0.03` linear guess: the encoder reads the gain index back from parameter register 0 and scales the digital compensation by 10^((dB - 20 dB)/20) around the calibration gain (x2 at 26 dB, about x75 at 57.5 dB, x0.5 at 14 dB). Unknown register values fall back to the calibration gain. Unit-tested (`gainRegisterFollowsTheM64282FdGainTable`).
- Simulated source: long Game Boy exposures are now integrated optically. The phone sensor previously capped at 10 ms so the ~30 fps cadence survived, and everything beyond was digital gain in the encoder — but digital gain cannot create photons, so on a scene where the Game Boy auto exposure asks hundreds of milliseconds the frame saturated to plain white (observed on device: 1048 ms requested, 10 ms integrated, brightness factor 13, mean tone 220/255). The phone now integrates requested/ratio up to 250 ms (above the 200 ms auto exposure cadence cap) and only the residual beyond that is digital gain; the frame rate drops in the dark the way a real Game Boy Camera does. The 10 ms ceiling and its ~30 fps promise are gone.
- Simulated phone-camera source models the sensor sensitivity gap: the phone sensor is far more responsive than the 1998 M64282FP, so the Game Boy exposure register now drives the phone sensor at exposure/ratio (ratio 8, clamped to the 10 ms cadence ceiling) instead of the raw exposure value, and the encoder divides the digital brightness compensation by the same ratio. The Game Boy auto exposure now selects realistic indoor exposures (tens of ms) in simulation instead of 1-4 ms. The ratio is an explicit calibration hypothesis (the M64282FP datasheet publishes no sensitivity figure); the javadoc documents the hardware calibration procedure (compare Auto exposure of a real GB Camera and the simulated source in the same scene).
- Also fixed in the simulated source: each captured frame is now encoded with the phone exposure that was actually in effect when its luma was captured, instead of the exposure just requested (which only reaches the sensor one or two frames later); every auto-exposure ramp step previously over- or under-compensated the stale frame, making the simulated exposure pump on lighting changes.
- Single-app deployment: the development scripts (`update-phone.ps1`, `adb-test.ps1`, `run-ui-tests.ps1`, `run-ui-crawler.ps1`, `panorama_lab.py`) now target the plain application id `com.mraulio.gbcameramanager`, and the isolated `.isolatedtest` build mechanism was removed. Device updates stay in-place (`adb install -r`, data preserved); installing the app under a second application id is no longer supported.

### Removed
- The orientation marker on the live framing grid (the small white triangle pointing up at the top of the frame, a leftover of the sensor-driven viewfinder rotation): the grid view now shows and hides with the rule-of-thirds lines it draws.
- Dead resources: 62 unused strings (with their 138 translations across fr, es, de, ca, pt-rBR), 4 unused drawables (`bg_usb_status_pill`, `side_nav_bar`, `ic_menu_gallery`, `ic_menu_slideshow`) and 2 unused layouts (`live_video_frame_picker`, `row_items_usb`).

### Fixed
- Multi-image tag picker: the tag autocomplete and the tag spinner in the multi-image edit dialog mapped the display tag names the wrong way (favourite tags picked from the list were saved as their display strings instead of the internal filter tags, so the favourite/super-favourite highlighting never applied). Both inputs now use the same display-to-internal mapping as the single-image dialog.
- RGB compose with mismatched channel sizes no longer saves a half-composed bitmap: the interactive RGB dialog shows the size error and keeps the previous image instead of displaying (and saving) a partially composed frame.
- Paperize batch save: saving several paperized images at once always wrote them to the same `paperized_<date>.png` file (each image overwrote the previous one) because the multi-file naming looked at an always-empty list. Each image of a batch now gets its own `paperized_<date>_N.png` file.
- Frame overlay no longer crashes when the frame bytes cannot be encoded: the image is returned without its frame overlay instead of throwing a NullPointerException.
- Save/export announcements: the gallery image export and the paperize save no longer show the "SAVED" toast when nothing was actually written (a storage failure now shows an explicit error message, translated in French).

### Added
- Brightness smoothing, a new preview-only live effect (Settings → Effect): a slow luminance servo (time constant about 1.5 s) tracks the mean level of the raw 2-bit frames and scales the four palette colors by a clamped gain (0.6x-1.6x, at most 3% per frame) so auto-exposure hunting changes the image brightness gently instead of popping frame to frame. It performs no spatial blending at all — each displayed frame is the current capture, only its palette colors are scaled — so there is no ghosting or remanence; frames without signal (near-black) leave the servo holding. The polarity is taken from the capture path (real sensor tone 0 = white, simulated source tone 3 = light). Photos and recordings never use the scaled palette. Unit-tested (`PreviewLumaGainTest`).
- Switch phone camera button in the live quick controls (between Settings and Flash, simulated source only): the simulated GB Camera can now run on the front (selfie) lens as well as the back one; the button stops the simulated capture and restarts it on the other lens, and the choice is remembered for the next sessions. With a real USB reader connected the button stays hidden.
- Automatic phone-camera fallback: when the live camera is asked to start and no candidate USB reader is detected, it starts on the phone camera (simulated GB Camera) after a toast instead of looping on the "no reader" error screen, and a background watcher polls every 3 s for a reader: when one appears it switches the live capture back to it automatically (requesting USB permission once per device); the fallback is abandoned as soon as a real reader session takes over. Leaving the live camera stops the watcher. Strings translated in fr, es, de, pt-rBR, ca.
- Sensor sensitivity calibration capture (debug builds): while the real GB Camera live view runs through a reader, `am start --es gbcam.action calib` also opens the phone's back camera with its own auto exposure and logs both sensors into one timestamp-shared CSV (`files/calibration/calib_<ts>/calibration.csv`): phone rows with the real CaptureResult exposure/ISO and mean luma of the 128x112 grid, GB rows with the exposure register, gain, voltage and mean 2-bit tone, plus one 128x112 PNG per second per source for visual comparison. `scripts/analyze_calibration.py` estimates the phone/M64282FP sensitivity ratio (median signal-per-microsecond slope per sensor in the linear region) and prints the suggested `GbCameraFrameEncoder.SENSOR_SENSITIVITY_RATIO` value. Unit-tested for the pure metrics (`SensorCalibrationTest`).
- The crash report share now attaches the full application log: when a saved crash is shared from the start-up dialog, the complete rotating log (rotated .1 plus current capture, the same export as the Settings "share logs" button) is exported off the UI thread and joined to the email as an attachment; the in-text 200-line tail stays as a fallback when the export fails.
- Actionable onboarding for reader compatibility issues: when the live camera cannot run on the connected reader (LK firmware older than L16, GBxCart RW without a connected CLK pin, GB Operator firmware without the SDK camera commands), the USB log shows a localized message naming the detected detail and the fix (flash LK firmware, check the CLK connection, update with the Epilogue Playback app) instead of a raw protocol error; the manual Retry button stays and no automatic retry loop runs on a hard incompatibility. A Joey Jr that answers nothing to the LK firmware query now gets a hint pointing to Lesserkuma's LK firmware. Classification is unit-tested (CameraCompatibilityTest). Strings translated in fr, es, de, pt-rBR, ca.
- Video recoloring from raw captures: Settings gains an optional "Archive raw frames" checkbox; when enabled, a recording writes a .gbcamraw sidecar next to the saved MP4 (every 2-bit capture with its timestamp, about 1.4 MB per 10 seconds). The video editor shows a "Recolor with a palette" action for videos that have a sidecar: pick a palette and the video is re-encoded from the archived 2-bit captures (every frame at its capture timestamp, no preview effects). The sidecar is deleted together with its video. Strings translated in fr (other locales fall back to English, as the existing video editor strings).

## v1.7.0 - 2026-12-13

### Added
- Live source picker: the USB icon in the live-camera top bar now opens a capture-source dialog listing every enumerated reader plus "Phone camera (simulated GB Camera)". The current source is marked; choosing a source while the live camera runs stops the previous capture and restarts the pipeline on the new one (USB permission and camera permission flows included, switching is refused during a firmware update). Strings translated in fr, es, de, pt-rBR, ca.
- Anti-flicker auto exposure (real hardware): once the auto exposure wants 10 ms or more, the FlashGBX-style controller pulls the exposure to the nearest multiple of 10 ms (the 50 Hz mains half period) whenever that correction stays within 12.5% of the value, so mains-lit LED and fluorescent lighting no longer bands or pulses; shorter exposures and large clipping corrections are unaffected. Unit-tested (`nextFlashGbxRaw` keeps the reference FlashGBX values).
- Simulated source (phone camera): the Game Boy exposure register now drives the phone sensor manually (auto exposure of the phone switched off, sensitivity clamped to the device range, exposure clamped to 10 ms to keep the ~30 fps cadence; longer Game Boy exposures continue with digital gain in the encoder). The phone auto exposure can no longer fight the Game Boy auto exposure over the same scene brightness, and manual exposure/gain adjustments have a real optical effect in simulation. Devices that refuse manual sensor control fall back to the previous auto request and digital-only brightness mapping.
- On-device crash reporting without adb: the UncaughtExceptionHandler now saves the last uncaught exception (device info + stack trace) in internal storage (`CrashReportStore`), and on the next start MainActivity offers to share it as text (plus the tail of the application log captured by AppFileLogger). This targets devices where the app cannot even boot and no adb access exists (first report: GrapheneOS, where the original app also crashes); the report is kept until it is shared or discarded. Strings translated in fr, es, de, pt-rBR, ca.
- Epilogue GB Operator support: the reader is identified with the official SDK handshake (PING + GET_INFO at 115200, CRC-32 framed 512-byte packets, source `operator-sdk-js` v0.3.0) instead of the LK firmware query, stored as its own per-port session with a dedicated camera clock profile. The live camera runs on the SDK CAMERA_START/CAPTURE/STOP ops: the app edge/dither registers are not sent (SDK defaults), exposure register = us>>4 and gain register = GAIN_REGISTER_VALUES[gain] (mapping hypothesis, unverified on hardware), and the cartridge type is checked at 0x0147 before capture. App firmware 10.1.0+ required; Read ROM/RAM and Dump remain unavailable for this reader (.sav size mismatch).

### Changed
- Live recordings keep every captured frame with its capture timestamp and never bake the preview effects into the MP4 (the encoder already worked this way); the README recording sections now say so, and the raw-archive re-renderer (diagnostic tooling) renders at 30 fps instead of 15 fps.
- The live H.264 encoder now uses full-range BT.601 luma with matching coefficients: for r=g=b the luma is exactly the input value, so the four palette grays survive the encode instead of being squeezed by the studio swing. The encoder setup is logged for diagnostics.

### Fixed
- Simulated reader (phone-camera live source): the raw `0x06` response to the `~` ACK-mode handshake no longer consumes the first 64-byte ACK window (it was read outside the host's window accounting, so the first SRAM read came back 63/64 and timed out), and a `~` recovery handshake sent while the reader waits for an ACK now resynchronises the transport instead of being swallowed as an ACK, which had left every later read stuck (60/64). Both regressions are covered by `SimulatedReaderTest`.
- Simulated live camera performance: capture went from ~1 fps to ~29 capture FPS on a Fairphone FP4 by (1) purging the simulated port without the full CH34x ACK-transport renegotiation (which cost three 200 ms `synchronizeCh34xReader` calls per frame), (2) skipping the 100 ms busy-polling sleep on the simulated link (real hardware keeps it), (3) silencing the high-frequency per-chunk transport DEBUG logs on the simulated link, and (4) requesting a fixed 30 fps AE range from the phone camera (auto exposure previously slowed the simulated sensor to ~15 fps in a dark scene). The full diagnostic report, WARN/INFO logs and error-path transport recovery are unchanged for real hardware.
- The "no edge" edge-processing mode is now encoded as N=0 with the 2-D selection (register byte 0x24, the only non-2D byte FlashGBX ever writes); the previous encoding (VH=00 or VH=01 with N=1) returned persistent all-white frames on tested hardware (GBFlash + GB Camera, exposures 560 us to 5.01 ms). Every other mode keeps its N half. Covered by `ClockToggleCommandTest`.
- Turning Auto on no longer resets the dither pattern and contrast chosen in Settings: `initialAutomaticCameraSettings` keeps the user's presentation settings and FlashGBX's sensor starting point (exposure, gain, edge, voltage).
- Gallery thumbnails that finish loading after a timeline rebuild are re-located by media identity instead of being dropped, so visible cells no longer stay on the placeholder; placeholder cells show a neutral drawable instead of the launcher icon, and the missing `share` translations were added to fr, de, es, pt-rBR and ca.
- Frame previews now apply the registered transparent positions, so the photo area shows through over the theme surface color instead of an opaque checkerboard (frame picker, import dialog, frames grid).
- Live photos are saved as captured, without the default black border around the 128 x 112 sensor frame. Instead of padding borderless captures with a black border for display, the gallery now scales them: a 3584-byte 128 x 112 capture is stretched (nearest neighbour, at the 2-bit pixel level) to the full 160 x 144 frame in the shared decode path, so it fills the gallery cell, the viewer, GB storage thumbnails, Samba PNG exports and panorama composition without black bars or sheared pixels. Captures that already carry a border are untouched, and unit tests cover the scaling (`GbcImageScalingTest`).

## v1.6.0 - 2026-12-12

### Added
- In-app GBFlash firmware update: when a GBFlash reader is connected, a "Update firmware" button flashes the bundled L16 firmware through the bootloader protocol ported from FlashGBX (`hw_GBFlash.FirmwareUpdater`): BOOTLOADER_RESET (0xF1) at 2 Mbaud, device re-enumeration, 0x21 query for the page size, page-by-page 0x24 writes with CRC16 and 1 s retry on mismatch, 0x23 finalize with the image CRC16; progress is shown in the USB log and a dedicated USB permission action is used so it never clashes with the camera permission flow. Firmware binary ships as `assets/firmware/fw_GBFlash_L16.bin` (39380 bytes, CRC16 0x3740); unit tests cover the CRC16 reference vector (0x4B37) and the packet framing. Strings translated in fr, es, de, pt-rBR, ca.
- Debug-only headless test hook (`BuildConfig.DEBUG` builds only, ignored in release): `adb shell am start -n <pkg>/.MainActivity --es gbcam.action live|usb|firmware|probe` opens the live camera / raw USB view, flashes the bundled firmware without the confirmation dialog (connect first, then 0xF1), or runs a raw CH340 baud/command sweep logged under `GBFlashFwUpdate`. `scripts/adb-test.ps1` wraps it: build + `adb install -r` (unchanged, data-preserving reinstall via `scripts/update-phone.ps1`) then `am start`, uiautomator tap by resource-id, diagnostic-report pull (`run-as ... cache/diagnostics`) and filtered logcat.
- UI test layering: reader communication is now behind a `gbxcart.SerialLink` interface (`UsbSerialLink` for the real port, `SimulatedReader` for a fake one) so unit and instrumented tests can drive a reader without hardware; `SimulatedReaderTest` covers the simulated transport. Instrumented UI tests added: `UiCrawlerInstrumentedTest` walks every reachable screen of the app by tapping navigation items automatically and screenshots each one, and `MainActivityNavigationInstrumentedTest` drives the drawer directly. `scripts/run-ui-crawler.ps1` / `scripts/run-ui-tests.ps1` run them over adb; the crawler regenerates `docs/screenshots/` (one PNG per screen + `crawl_report.json`) so the docs stay in sync with the real UI.
- Project knowledge base for AI agents: `AGENTS.md` at the repo root is the common source of truth (development rules, verified-vs-documented-vs-hypothesis confidence levels, no invented VID/PID or protocol facts), `.github/copilot-instructions.md` now only points to it, and `.vibe/config.toml` holds prudent Mistral Vibe defaults (ask on approval, deny outside workdir). `docs/knowledge/` documents the real app architecture, USB management, reader protocols, compatibility state and decisions; `docs/data/` holds structured device/VID-PID/protocol/test/issue data.
- Debug-only app-update helper for the test loop: building the plain debug variant and `adb install -r` keeps the production package data intact; see `scripts/adb-test.ps1`.

### Changed
- Material 3 UI harmonization day/night: shared button kit (`AppButton`, `AppButton.Secondary` outlined with the neutral M3 outline, `AppButton.Destructive`, `AppButton.Accent`), section headers and common page/grid dimensions (`values/dimens.xml`); the app bar follows the theme properly in night mode.
- Game Boy Camera test palette: the chrome now uses the console's four grayscale shades (white / #AAAAAA / #555555 / black) instead of the previous navy/lavender/cream scheme — white day background, pure black day app bar, dark gray night app bar with white text, gray cards and containers, gray selections; only semantic colors keep their hue (save green, destructive red, USB status dots, RGB sliders, user-chosen tag pastels). Legacy color resources are aliased onto the centralized palette so no layout or Java reference churns.
- Welcome flow split: with no reader connected the app opens on the gallery instead of the USB view, keeping connection details out of the way; the settings and connection screens stay reachable from the drawer.
- Removed the Orientation sensors diagnostic screen (drawer entry, navigation destination, fragment, layout and strings); the panorama feature still uses the sensors independently.
- Split the reader wire protocols into dedicated per-device classes (`gbxcart/ReaderProtocol` with `GbxCartRwProtocol`, `GBFlashProtocol`, `GameBubProtocol`, `JoeyJrProtocol`, `GenericLkProtocol`, resolved by `ReaderProtocols`), mirroring the hw_*.py variants of FlashGBX in `context/`; `GBxCartCommands` now delegates probe baud, CH34x sync, Joey Jr handshake, baud switch, GBxCart RW ACK transport, SRAM chunk sizes and live-camera compatibility to the resolved protocol, so every supported reader (GBFlash CDC/CH340, GBxCart RW, Game Bub, Joey Jr) works in live camera mode.
- Align GBxCart RW ACK-transport negotiation with FlashGBX: only PCB 5/6 with LK firmware L16 (PCB 101 Mini stays raw), and Game Bub live camera also accepts the "E" firmware signature.

### Fixed
- Firmware update no longer races the reader's USB re-enumeration: the DETACHED broadcast does not close the port mid-flash, the reader picker no longer tears the connection down during an update, `confirmFirmwareUpdate()` no longer crashes on a null context, and after a flash the stale app-mode connection is released and the "Update firmware" button re-evaluated so a reader left in bootloader mode can be rescued immediately.
- CH340 firmware probe now also tries 2 Mbaud (GBFlash app sessions run at 2 Mbaud, like FlashGBX `hw_GBFlash.Initialize` with max_baud=2000000), so a GBFlash on CH340 (1A86:7523) is identified instead of failing with an empty firmware query; GBxCart RW still probes 1.5 Mbaud first.
- The bootloader reset (0xF1) is sent at 2 Mbaud on a port the flasher opens itself when no app session is up (matching `FirmwareUpdater.TryConnect`), so a GBFlash whose app-mode probe failed can still be switched to the bootloader and flashed/rescued.
- UI: when firmware identification fails but a GBFlash can still be rescued (last identified reader + one plugged in), the USB log now shows a "reader may be stuck in bootloader mode — use Update firmware" hint pointing at the rescue button; firmware-update strings are now translated in all maintained locales (en, fr, es, de, pt-rBR, ca).
- UI layout: the mode radio group in the USB view is a horizontal scroll strip and the mode action buttons sit in horizontal autosized rows (Read ROM + Update firmware, Dump PHOTO! ROM + Live Camera) instead of stacking vertically; remaining hardcoded labels (`rbApe`, live-camera start button, live status default) moved to string resources translated in en, fr, es, de, pt-rBR, ca.
- Detect CH9102F (0x1A86:0x55D4) readers by registering them with Ch34xSerialDriver, and auto-launch on USB attach for GBFlash CDC (0x16C0:0x27DD) and GameBub (0x1209:0xB010) via usb_device_filter.xml; the empty-driver branch of connect() now logs every enumerated USB device into the diagnostic report instead of failing silently.
- Assign MainActivity's static UsbManager in onCreate and close the UsbDeviceConnection when port opening fails.
- Bounds-check .sav parsing in SaveImageExtractor (truncated slots, 30-entry photo vector, full file reads, try-with-resources).
- Stop USB/thread leaks in the gallery: connect() returns success and releases port/connection, onNewData guards detached views, onDestroyView closes the serial resources, and ExtraGallery reuses one thumbnail executor with a recycled-holder guard.
- Guard startup crashes: corrupt sort preference falls back to CREATION_DATE, missing gbcam01 frame and deleted palettes no longer NPE.
- Run reader connect and firmware probing off the UI thread (AppTask) to avoid ANR; UI updates are posted back to the main thread and overlapping connection attempts are rejected.
- Cap the USB permission-visibility retry loop at 20 attempts (5 s) instead of retrying forever, and use the API 33 typed getParcelableExtra for UsbDevice extras.
- Keep the USB attach/detach/permission receiver registered while the fragment is stopped so DETACHED is never missed, and stop the SerialInputOutputManager in onStop/onDestroyView.
- Record the USB devices enumerated at detection-failure time into the diagnostic session and export them as `enumerated_usb_devices` in the report (report_version 6); the USB view now lists the devices seen (VID:PID) with a retry hint when no compatible reader is detected.
- Release AudioRecord/MediaCodec/MediaMuxer/MediaExtractor handles even when stop() throws (nested try/finally); drop the oldest frame instead of failing when the live-video queue is full; make VideoEditExport.cancel() idempotent and safe before start.
- Bound imported photo decode to 2048 px via inSampleSize (two-pass decode, streams closed) and evict the bitmap/disk caches in onTrimMemory on low memory.
- Make the shared collections thread-safe (synchronized gbcImagesList/hashFrames/hashPalettes/filteredGbcImages with monitored iteration sites) and move live-photo hashing/decoding off the UI thread into an AppTask.
- Reuse the shared Room instance in Samba sync with a single image_data query instead of N+1, and fail permanently (Result.failure) when the automatic backup lacks media permission instead of retrying forever.
- Restore backup extras (sessions/settings/media) in independent blocks, skip malformed hex tokens in convertToByteArray, clamp the rotation index, and use String keys in ImageDao.
- Implement TileCodec.decode (was a blank-bitmap stub) with palette fallback, zero-pad truncated tiles in ImageCodec, parse GbcPalette colors defensively, guard FileMetaParser against short .sav data, and remove the mutable static saveType in HomebrewRomsMetaParser.
- Move cleartext config to res/xml/network_security_config.xml, give USB_DEVICE_ATTACHED its own intent-filter, drop the empty lib_name meta-data, and harden UncaughtExceptionHandler (try-with-resources log writer, crash dialog guarded, string resources).
- DiskCache now hashes keys (SHA-256), evicts oldest entries past 64 MB (LRU by lastModified) and uses try-with-resources.
- Cap PicoGbSerial StreamParser payloads at 8 MB and harden PrintOverArduino (5 s transfer timeout, endpoint guard, transfer result check, interruptible thread, UI-thread appends, string resources).
- LoadingDialog tolerates dead activities (guarded show/dismiss/window) and updates its text without spawning a thread per call.
- Move 19 hardcoded USB/live-camera UI strings to @string resources with format args.
- Let tablets (sw600dp+) use free orientation while phones stay locked to portrait (config flag in values/bools.xml, applied programmatically in MainActivity).
- Translate the 29 new USB/live-camera/print strings in fr, es, de, pt-rBR and ca.
- Preserve mUri, mOpenedFromUsb, openedFromFile and autoCameraOnLaunch across activity recreation (onSaveInstanceState), make navigationView an instance field (updateNavigationView is now called via requireActivity()), and clear StaticValues.fab + dismiss the load dialog in onDestroy so no view/activity leaks through statics.
- AppTask gains bindToLifecycle(LifecycleOwner): every task launched from UsbSerialFragment (14 sites) is cancelled when the fragment is destroyed, so no background USB work outlives the view.
- Align the GBFlash live-camera sequence with FlashGBX: CartPowerOn-style QUERY_CART_PWR dance, no cart power-cycle before capture, DISABLE_PULLUPS/mode/5V re-applied after power-on, 2 Mbaud serial for GBFlash, single-byte cartridge type read at 0x0147, CLK_TOGGLE frequency clamped on firmware < L16, and a GET_SWITCH_STATE diagnostic probe on fw>=15.
- Detect and list every compatible USB reader instead of silently taking the first one: CameraUsbDevices.findAllCandidates() enumerates all candidates, connect() prefers the reader remembered in SharedPreferences (new picker button next to the USB status dot lets the user choose among all enumerated serial devices and reconnects to the selected one), and multiple detections are logged to the diagnostics and the on-screen log.
- :app:lintDebug now passes with zero errors: API-24-only calls replaced with API-23-safe equivalents, MediaExtractor flags translated to MediaCodec flags in LiveAudioVideoMuxer, back-press callback bound to the view lifecycle, TouchImageView extends AppCompatImageView, app:tint in layouts, @UnstableApi opt-in on the 25 media3-touching classes, and MissingTranslation/PropertyEscape disabled in the lint config.

## 1.5.8 - 2026-12-09

### Fixed
- Match FlashGBX's GBxCart RW camera detection by reading the complete 0x150-byte ROM header and applying the reader bootleg workaround before checking type 0xFC.

## 1.5.7 - 2026-12-09

### Fixed
- Report GBxCart power changes as failed when the L16 ACK transport cannot be restored afterward.

## 1.5.6 - 2026-12-09

### Fixed
- Implement GBxCart RW L16 ACK-window transport matching FlashGBX, including 64-byte receive acknowledgements, FF escaping, CH34x resynchronization, and safe raw-mode fallback when unsupported.

## 1.5.5 - 2026-12-09

### Fixed
- Use exact 64-byte GBxCart RW SRAM read commands to avoid truncated final CH34x transfers before the live preview.

## 1.5.4 - 2026-12-09

### Fixed
- Match FlashGBX PocketCamera live view sequencing for GBFlash: trigger 0x03, exposure-derived 1 MHz clocking, grouped register writes, and the `E4 1000 03 A0` initial registers.
- Use FlashGBX's low-light contrast matrix and ROM-derived automatic exposure for live capture.
- Reduce GBxCart RW camera SRAM reads to 1 KiB commands to avoid incomplete CH34x transfers.

## 1.5.3 - 2026-12-08

### Fixed
- Correct live-camera automatic exposure limits so register values are not mistaken for microseconds.
- Restore single-byte camera-register writes for the known GBFlash v1.3a profile while retaining bulk writes on other LK readers.
- Decode the firmware cartridge-power capability independently from the cartridge switch flags.

### Improved
- Preserve the latest partial camera read in diagnostics and log the initial camera busy status and repeated all-`FF` frames without treating them as proof of a hardware fault.

## 1.5.2 - 2026-12-08

### Improved
- Include the five latest live-camera frame payloads in the reviewed diagnostic report, with firmware, capture status and USB transfer details.
- Probe Game Bub and Joey Jr at their documented 2 Mbaud LK rate; retain reader-specific SRAM transfer sizing.
- Use Temurin JDK and the Node 24-compatible checkout action in the release workflow.

### Fixed
- Reset the DMG memory-bank controller before camera access and retry an incomplete SRAM frame read once from its start.

## 1.5.1 - 2026-12-08

### Fixed
- Correct live-camera exposure byte order and batch camera-register writes to match the LK firmware protocol.
- Synchronize CH34x framing, retry GBxCart RW firmware detection at 1.5 Mbaud, and use reader-specific SRAM transfer sizes.
- Restore camera SRAM control lines and reader auto-poweroff settings after capture, including failed or cancelled transfers.
- Reject non-Camera cartridges before initializing camera registers.
- Initialize the gallery disk cache when saving a live-camera photo before the gallery has been opened.

## 1.5.0 - 2026-12-08

### Improved
- Add a camera shortcut to the gallery and media viewer, and hide panorama status outside an active panorama.
- Harmonize the gallery and media viewer with the live camera's black surfaces and dark controls, including the navigation bar background.
- Replace the gallery app bar with floating controls and keep videos centered in the media viewer.
- Update Media3 to address a known video speed export stall affecting videos without audio.
- Edit live videos with trim handles, speeds up to 10× and optional audio removal, exporting to a separate MP4.
- Open the latest media from the live camera in an in-page photo, video and panorama viewer, with swipe navigation, a dedicated photo-editing mode and a button to return to the gallery grid.
- Keep firmware capabilities and the selected camera profile in an immutable session scoped to each USB serial port, preventing one reader's settings from leaking into another connection.
- Separate firmware payload reading, response decoding and hardware-profile selection; camera capture consumes the profile selected during that connection's identification.
- Clear per-port firmware sessions when probing ports, closing the USB connection, or receiving a USB detach event; test firmware identification and failed-query invalidation with a simulated serial port.

## 1.4.18 - 2026-12-07

### Improved
- Reopen the USB device connection between serial-port probes so composite CDC interfaces are tested independently.
- Record CDC port-to-interface mappings and endpoint details in diagnostics.
- Compare the first ten live-camera frames and log checksums for the full frame and eight frame bands without storing image data.
- Match FlashGBX's live-camera trigger, exposure-derived clock count and default 1 MHz clock rate.
- Require LK firmware L16 or newer and reject GBxCart RW board revisions without a connected CLK pin for live camera.
- Preserve the 1.4.16 trigger and clock-polling sequence for the identified GBFlash v1.3a configuration.
- Select and log explicit camera clock profiles for Game Bub, Joey Jr, GBFlash, GBxCart RW board revisions, and generic LK readers.

## 1.4.16 - 2026-12-07

### Added
- Support additional LK firmware readers: Game Bub, Joey Jr, and GBFlash in CDC mode.
- Include USB interface IDs in diagnostic reports to help identify composite-device serial ports.
- Add orientation-aware panorama capture session controls.

### Improved
- Probe available serial ports until the reader responds to the LK firmware protocol.
- Enable Joey Jr's LK firmware mode during connection and handle Game Bub USB packet boundaries.

## 1.4.15 - 2026-12-07

### Fixed
- Match the GBxCart LK firmware query protocol: retain a final capability byte delivered in a separate serial read and decode bootloader-reset and device-serial flags independently.

## 1.4.14 - 2026-12-07

### Fixed
- Preserve the final firmware capability byte when CH34x delivers it as a separate serial read chunk.

## 1.4.13 - 2026-12-07

### Added
- Capture and export multi-frame panorama sessions with device-orientation tracking.
- Add an orientation diagnostic view for panorama setup.

### Improved
- Integrate panorama sessions into the gallery timeline and panorama export flow.
- Expand live-camera diagnostics and refine USB camera controls.

## 1.4.12 - 2026-12-07

### Improved
- Include connected USB device VID/PID and interface classes in diagnostic reports, including unrecognized devices.

## 1.4.11 - 2026-12-06

### Improved
- Probe each CDC serial port until a valid GBxCart firmware response is found.
- Add bounded live-camera and firmware capability details to diagnostic reports.
- Report a missing bootloader-reset capability flag as unknown instead of false.

### Fixed
- Trigger live-camera captures with exposure-derived clock pulses to avoid reading stale SRAM frames.
- Wait through transient empty CDC reads while receiving GBxCart acknowledgements.

## 1.4.10 - 2026-12-06

### Added
- Document support for the original Nintendo Game Boy Camera cartridge.

### Improved
- Add the camera operation stage to diagnostic reports so connection, setup and frame-read failures are distinguishable.
- Move the accessible USB connection indicator into the live camera control row and remove its separate text row.
- Continue firmware queries across transient empty serial reads.

### Fixed
- Read live camera SRAM in bounded chunks to avoid truncated frame transfers on USB serial adapters.

## 1.4.9 - 2026-12-06

### Added
- Create named capture sessions that group live photos and videos in the gallery and prefix new media filenames.
- Configure hourly Samba sync for missing photos and live videos on unmetered networks.
- Back up the database, sessions, settings and accessible app media automatically every hour, retaining seven rotating copies in shared Downloads.

### Improved
- Refresh the gallery, palette editor and USB connection controls, including session headers and selection indicators.
- Restore complete backups without overwriting existing media, and report backup failures in Settings.

### Fixed
- Prevent gallery session rows from overlapping before scrolling, including mixed photo and video rows.
- Match empty space around gallery photos to the gallery background instead of white.

## 1.4.8 - 2026-12-05

### Added
- Export a reviewed, versioned JSON diagnostic report by email from Settings and the global debug action.
- Keep a debug-report action available during the immersive live camera view.

### Improved
- Show photos and live videos together in one chronological gallery grid.

## 1.4.7 - 2026-12-04

### Fixed
- Support legacy GBxCart firmware L1-L11 live camera clock pulses.

### Improved
- Show the firmware response payload in connection diagnostics.
- Add a copy-diagnostics action after connection and live-camera failures.

## 1.4.6 - 2026-12-04

### Fixed
- Send the firmware-required default clock frequency byte with `CLK_TOGGLE` on L16 and newer, fixing live camera initialization timeouts on recent GBxCart RW firmware.

## 1.4.5 - 2026-12-04

### Fixed
- Accept modern GBxCart firmware responses that omit only the optional bootloader-reset capability flag.
- Preserve power-control support when that optional flag is absent; still reject responses missing the required power-control flag.
- Detect padded CH34x firmware responses when the optional final flag is missing.

### Improved
- Show the received firmware payload in the on-screen connection diagnostics.
- Add a localized button to copy connection diagnostics for support and troubleshooting.

## 1.4.4 - 2026-12-04

### Added
- Adaptive software microphone gain during live video recording.
- Quick-access icons for live camera auto exposure, flash, palette, settings, close, and gallery.
- Compact live camera controls and readable exposure units.

### Improved
- Live video without blending preserves captured frames and uses integer scaling for sharper pixel edges.
- Automatic exposure uses a robust central measurement, faster acquisition, smoother tracking, exposure-band hysteresis, and a cadence-aware upper limit.
- Automatic exposure favors a brighter image and reports exposure, gain, and clipped areas.
- H.264 recording uses a higher bitrate for cleaner pixel-art edges.