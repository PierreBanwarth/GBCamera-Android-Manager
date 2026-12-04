# GBCamera Android Manager
Turn your Game Boy Camera and an Android phone into a digital camera: preview the sensor live through a [GBxCart](https://www.gbxcart.com/), take photos, record videos, and explore your images in the gallery. The app also imports existing cartridge photos and supports the original gallery and printer workflows.

## What you can do

- **Shoot live:** view the sensor, adjust exposure and other image settings, choose a palette or dither pattern, and use an optional framing grid or phone torch.
- **Record video:** save an MP4 with capture timestamps, optionally with microphone audio and temporal effects. The effects render at 15 fps; with effects off, every captured frame is kept.
- **Manage photos:** import cartridge images, edit palettes and frames, create animations and HDR images, share, export and back up your gallery.
- **Work with hardware:** use GBxCart, [Arduino Printer Emulator](https://github.com/mofosyne/arduino-gameboy-printer-emulator), compatible serial readers and a Game Boy Printer.
- **Extract a video image:** seek to a frame and save a PNG to the phone.

Videos and photos currently appear in separate sections of the app gallery. Video frames are encoded with the active palette; changing the palette of a saved video is not yet available. Extracted PNGs retain the encoded colors and are not editable Game Boy photos in the app.

## Getting started

1. Connect the Game Boy Camera cartridge to a supported USB reader and connect it to your Android phone.
2. Open **Camera** in the side menu and grant USB permission if prompted. When a compatible USB serial reader is detected on a fresh launch, the app opens the camera automatically.
3. Use the controls above the preview for the framing grid, dither pattern and edge mode. Select a palette and open **Settings** for exposure, automatic adjustment and video effects.
4. Tap the white shutter for a photo, or the red shutter to start and stop video recording. Enable the microphone in **Settings** before recording if you want sound.
5. Open **Gallery** to view photos and live videos, edit photos or extract an image from a video.

Capture speed depends on exposure, the reader and USB transfer. The framing grid is only an overlay and does not appear in saved media. Automatic reader detection uses shared USB identifiers and cannot guarantee that a connected device is a GBxCart.

For the original gallery workflows, see the upstream [wiki](https://github.com/Mraulio/GBCamera-Android-Manager/wiki/Gallery), which may not reflect the live camera features.

## Background and releases

This project builds on Mraulio's original Game Boy Camera gallery and cartridge manager, created as a final study project. The upstream [releases](https://github.com/Mraulio/GBCamera-Android-Manager/releases) describe the original application; features in this development repository may not be present there.

## How this fork extends the original app

The original photo gallery, cartridge import, editing, printer and backup workflows remain. This fork adds a direct, phone-sized live camera workflow around the Game Boy Camera sensor:

- **Connect and preview:** communicate with the camera through a USB serial reader, detect supported FTDI and CH34x reader IDs at startup, and show the live 128 × 112 sensor image. USB ID detection is only a hint; other products use the same chips.
- **Compose and capture:** adjust exposure, sensor gain, edge processing and dithering; choose a palette; toggle a framing grid and the phone's LED torch; save a cartridge-resolution photo or record a video.
- **Keep capture responsive:** serial capture, preview decoding and video encoding run on separate workers. Frames carry monotonic timestamps so slow USB transfers and variable exposure do not block the interface.
- **Improve live video:** encode each captured frame when effects are off, or render optional temporal transitions; optionally record phone-microphone audio with software gain control.

The live camera is a software view of the Game Boy Camera sensor, not the Android phone camera. The **Flash** control operates the phone's LED torch; it does not control a flash on the cartridge.

## Building

Clone this repo, prepare [Android Studio](https://developer.android.com/studio) and open the project. You can test the app in the emulator or build it (you need the adequate Android SDK) and get the apk file. You may need to modify _AppDatabase.java_ file and delete the _autoMigrations_ annotation.

### Updating the existing development app on Windows

With Java 17, the Android SDK and an authorized ADB connection, run `powershell -ExecutionPolicy Bypass -File .\scripts\update-phone.ps1` from the repository root. If more than one device is connected, pass `-Device <adb serial>` from `adb devices`. The command builds the current working tree and updates only the already installed, enabled `com.mraulio.gbcameramanager.isolatedtest` debug app, then compares the installed APK checksum with the build. It never uninstalls an app or installs a missing one. Android rejects an update signed with a different key or with an incompatible version code; keep the original debug keystore and do not uninstall to work around that error. The original, differently signed application is not modified.

An in-place update normally preserves app data, but it is not a backup: keep independent backups, particularly before database migrations, and avoid updating while a recording is in progress. This command is manual and does not watch files or automatically retry a failed update.

## Importing PHOTO! rolls
PHOTO! keeps the current roll in camera RAM and up to seven saved rolls in flash, after the 128 KiB program ROM. Use **Read RAM** for the current roll and **Dump Full PHOTO! ROM** for the seven flash slots; import the images from each operation separately. The full ROM dump and all seven 128 KiB slot files are kept in the PHOTO ROM Dumps folder, even when a slot is not recognized. If no saved slots are detected, check the cartridge's physical switch and compare the dump with PHOTO!'s Flash Storage menu.

Save decoding and Drive uploads run in the background.

## Live camera and video

While the live camera is running, **Record video** starts an MP4 and **Stop recording** saves it. With **None** selected under temporal effects, each captured frame is encoded once at its capture timestamp; the video does not invent duplicate frames to reach 15 fps. With **Smooth transitions** or **Temporal trail**, the renderer produces a 15 fps output from the captured images. Videos are silent by default. To include sound from the phone's microphone, enable **Record sound with phone microphone** in Settings before recording and allow microphone access when Android asks. The setting is captured at recording start. If access is denied, disable the option to record a silent video; microphone errors are reported rather than silently saving without sound. The microphone stops when recording stops or the camera is left.

Capture remains asynchronous. Each received frame is timestamped with a monotonic clock when its serial transfer completes. With effects off, the recorder consumes the bounded queue in order and writes each captured frame once; if the encoder cannot keep up and the 16-frame queue fills, recording fails visibly rather than silently dropping frames. The last image is held through the requested stop time. With either temporal effect enabled, the video worker samples at fixed 15 fps ticks: it holds the latest image when a capture is late, and multiple captures arriving before a tick can be skipped by that output. The FPS shown on screen is the measured capture rate, not necessarily the encoded rate. The video begins at the first capture and stops at the requested time. Microphone capture starts after that first frame on a separate worker and is encoded as 44.1 kHz mono AAC at 96 kb/s. Audio sample timing uses the audio device's boot-time timestamp when available, otherwise an estimate based on the first read; its offset relative to the first video frame is preserved when the tracks are muxed. Startup can therefore contain a short silent interval, and device buffering and timestamp support can affect synchronization accuracy. Encoding, muxing and export run off the capture thread; an encoder more than two seconds behind fails the recording visibly. On Android 10 and later, recordings are saved to Movies/GBCamera Manager for the phone's media gallery, with an additional copy in the configured export folder if there is one. On older Android versions, recordings use the configured folder or the app's private Movies directory, which other gallery apps may not display.

### Live controls: palette, photos, flash and sound

- **Palette in real time:** tap **Palette** and select any available four-color palette. The preview uses it on the next incoming frame, without reconnecting or recapturing the cartridge. A photo stores the palette ID with its raw Game Boy Camera image. Video frames also retain the palette that was active when each frame arrived, so changing palette during recording changes subsequent frames. A completed MP4 is already color-encoded and cannot be recolored in place.
- **Photos:** the white shutter saves the latest received 128 × 112 sensor frame as an editable Game Boy Camera photo in the app gallery, along with its palette. It saves the camera frame, not the enlarged video frame; the framing grid and temporal video effects are not baked into the photo.
- **Video:** the red shutter starts and stops recording. With effect **None**, each captured frame is encoded once at its capture timestamp. **Smooth transitions** and **Temporal trail** are selected in Settings and fixed for that recording. The last captured image is held to the stop time.
- **Phone flash:** **Flash** switches the phone's rear-camera LED torch on or off; it is not a flash on the Game Boy Camera. The control is disabled if Android reports that no suitable torch is available. The app turns the torch off when leaving the live camera and remembers the requested preference for the next session.
- **Framing and sensor controls:** the top strip has a rule-of-thirds overlay, dithering and edge-processing selectors. The grid is only a composition guide and is never saved. Dither and edge settings affect the sensor's captured pixels. Manual exposure can be snapped to Game Boy Camera exposure steps or adjusted continuously; Settings also exposes gain, output voltage, contrast and dither highlight mode.
- **Microphone:** enable **Record sound with phone microphone** in Settings before starting video and grant Android's microphone permission. Audio is optional and disabled by default. It records mono 44.1 kHz PCM, encodes AAC at 96 kb/s and applies bounded software gain to reduce digital clipping; it cannot repair distortion that occurs inside the phone microphone before capture.
- **Automatic adjustment:** use the Auto icon in the quick-control strip or the matching checkbox in Settings. Auto disables manual sensor sliders; switching it off holds the current sensor values, and switching it on again continues from those values. **Restore default camera settings** resets sensor parameters to minimum exposure (256 µs) and disables Auto without resetting the palette or video effects.

The Settings panel overlays the lower preview and scrolls independently; opening it does not resize the live image. Palette, sensor settings, Auto, exposure-step mode, video effect and strength, microphone option and flash preference are remembered between sessions.

### Automatic exposure

Automatic exposure is designed for the Game Boy Camera's slow, variable-rate sensor rather than for a modern phone camera. It starts at the hardware minimum of 256 µs to avoid blowing out the first image, then increases exposure quickly while the measured image is far from the target. Near the target it uses smaller, damped changes; a large lighting change returns it to fast acquisition. You can turn Auto off to hold the current values, then turn it back on to continue adjusting from those values.

For each raw frame, the controller measures the central 8 × 8 camera tiles. A tile score ranges from 0 (white) to 192 (black). The 64 scores are sorted and the brightest and darkest 10% are excluded from the average so small highlights or shadows have less influence. The target score is 80. Small frame-to-frame changes are filtered; a change of 32 points or more resets the filter to reacquire quickly. A dead band prevents continual corrections near the target.

During acquisition, exposure changes are limited to a factor of 6 per frame; during tracking, the maximum factor is 3. Tile clipping statistics provide separate highlight and shadow safeguards. Gain and output-voltage bands change with exposure, with 10% hysteresis around band boundaries to reduce switching back and forth. In high-contrast scenes where both highlights and shadows are clipped, exposure is held because changing it cannot recover both ends at once.

Auto exposure is capped at 200 ms and further limited to 75% of the most recently measured capture interval, with a 256 µs floor. This avoids allowing exposure alone to consume the whole capture period, but cannot guarantee a particular frame rate: USB transfer, reader firmware, sensor processing and the scene all affect cadence. Manual exposure retains the sensor's wider range. The status line reports capture FPS, exposure, gain and the percentage of measured tiles near clipping. These values are a control estimate, not a histogram of the final palette-colored output.

### Video image quality

The source image is 128 × 112 pixels with an 8:7 aspect ratio. The encoder chooses the largest supported integer scale from 4×, 2× and 1×, preserving the aspect ratio and keeping pixel boundaries aligned instead of using a smoothing resize. On a device supporting 4×, the MP4 is 512 × 448. The video uses H.264 with a higher bitrate for pixel art, but it is still a lossy YUV 4:2:0 encode, not a lossless copy of the original 2-bit camera data. Each frame is encoded with the palette attached to that capture; changing palette during recording affects later frames, while already saved MP4 colors cannot be edited in place.

When microphone audio is enabled, the app reads mono PCM from the phone microphone and applies software automatic gain before AAC encoding. It measures each audio chunk's peak and targets 45% of full scale (about -7 dBFS), with gain bounded between 0.05× and 4×. Loud peaks are attenuated immediately to avoid clipping in the digital path; quieter audio is raised smoothly, faster during roughly the first second and more slowly afterwards. This can prevent clipping introduced by digital gain, but cannot undo distortion if the phone microphone or its input circuitry clips before Android receives the samples. The app does not set the phone's hardware microphone gain.

Choose **Camera** in the main menu to connect to the GBxCart and open the live camera directly; accept the Android USB permission prompt if requested. On a fresh launcher start, the app also opens the camera automatically when it detects a supported FTDI or CH34x USB serial reader; otherwise it opens the gallery. These USB identifiers are shared by other devices, so detection cannot guarantee that the connected device is a GBxCart or GBFlash. Opening a file still takes priority, and restoring an existing screen does not restart the camera. Connection failures are shown in the camera view; the app retries every five seconds while the camera screen is active, or immediately with **Retry now**. If USB permission is denied, use **Retry now** to request it again. Closing the camera or leaving the app stops retries. The live camera uses the available width for its preview. Above the preview, the framing grid button and drop-downs for dither pattern and edge mode are in a horizontally scrollable strip. The drop-downs are disabled during automatic adjustment, like the other manual sensor controls. The grid is an overlay and is not included in photos or videos. The white shutter saves a photo, and the red shutter starts or stops video recording. The scrollable control strip brings **Palette**, **Settings**, **Flash**, and **Close camera** together; swipe sideways if necessary to reveal the remaining controls. **Settings** opens a vertically scrollable panel over the lower preview without resizing it. The selected palette, sensor settings, automatic adjustment, exposure steps, effect and strength, microphone option and flash choice are remembered. **Restore default camera settings** restores the original sensor settings with minimum exposure (256 µs), turns off automatic adjustment and saves the result; it leaves the palette, effects and other options untouched. Fresh installations also start with minimum exposure, while existing saved settings are preserved until changed. The microphone is used only while recording and still requires Android permission. The torch is turned off when leaving the camera and switched on again on the next camera start if it was selected. **Palette** selects from the photo palettes for the live preview, saved photos and subsequently captured video frames. A video contains the selected colors as captured; its palette cannot yet be changed after recording. **Gallery** leaves the camera for the photo gallery, and **Close camera** returns to the USB tools. **Flash** controls the phone's rear torch continuously for the preview and video; it is not synchronized to an individual Game Boy Camera exposure. It is disabled when unavailable and turned off when leaving the camera. Leaving the camera also finishes an active recording.

The gallery shows live videos above the photo grid. Scroll through the thumbnails and use the video page controls to access all recordings. Loading the gallery also copies older live videos in Downloads/GBCamera Manager/Images or the currently configured export folder to Movies/GBCamera Manager on Android 10 and later; the original files are kept.

### How smooth transitions work

The Game Boy Camera produces frames at a variable rate limited by exposure and USB transfer. **Smooth transitions**, available under **Settings**, creates intermediate images between captures; it does not make the sensor capture more frames or predict actual motion. It is off by default. The preview setting can be changed during capture; a recording uses the setting selected when recording starts.

1. The capture worker reads a raw frame, timestamps it with a monotonic clock when the transfer completes, and sends it to the preview and recording paths. The preview decoder keeps only the latest pending frame if it falls behind, so the USB reader does not wait for the display.
2. The raw 2-bit pixel indices are converted to RGB using the selected palette. On arrival of a new image, the preview starts a 200 ms fade from its current appearance to the new image. For each color channel, the conceptual calculation is:

   ```text
   weight = clamp(elapsed_since_transition / 200 ms, 0, 1)
   output = (1 - weight) * previous + weight * new
   ```

   The first image is displayed immediately. During a fade, the preview draws the previous image fully opaque and overlays the new one with increasing opacity. This avoids the brightness dip caused by fading both layers against black. It requests redraws roughly every 16 ms, subject to Android's display scheduling. If another frame arrives before the fade ends, the currently blended appearance becomes the starting image for the next fade, avoiding a sudden jump.
3. Video uses the same causal idea on its own worker, but samples the blend at fixed 15 fps timestamps (`first_capture + frame_index / 15`). When no new capture arrives, the fade completes and the last image is held. When several captures arrive before an output tick, their transitions are processed in timestamp order. Output buffers are reused; if the bounded 16-frame capture queue fills or the encoder falls more than two seconds behind, recording fails visibly rather than accumulating unlimited delay.

Blending **after** applying the palette allows each capture to keep its selected colors, but intermediate pixels may have colors outside the four-color palette. It can soften motion and reduce visible jumps, at the cost of ghosting and a transition delay of up to 200 ms; it cannot remove flicker already present in the captured frames. The preview and video use different clocks and can look slightly different under load. Photos are saved from the last displayed raw capture with its palette, not from a blended image.

**Temporal trail (experimental)** is a separate selectable mode, not a combination with the fade. It averages up to three recent palette-colored captures. At 100% strength the newest, previous, and oldest images have weights of 50%, 30%, and 20%; at 0% only the newest is used. At intermediate settings, the previous and oldest weights scale linearly and the remaining weight goes to the newest. Missing history is assigned to the newest frame, so startup does not darken the image. History is reset after a gap longer than two seconds, when the preview effect or strength changes, and at the start of each recording. This is a capture-count window, not a fixed-time exposure: irregular capture intervals change the time covered. A slower or busy preview can skip captures that the recording processes.

The trail updates on new captures and is held between them; it does not interpolate motion or produce more sensor frames. It can soften noise and create a long-exposure look, but moving subjects leave trails, and palette changes can temporarily mix colors. The slider applies to the preview immediately; video uses the mode and strength selected at recording start. Photo capture remains unfiltered. Select **None** for the original image, **Smooth transitions** for the original cross-fade, or **Temporal trail** to compare the experimental effect.

The grid icon toggles a rule-of-thirds framing overlay on the preview. It is remembered between sessions and is not included in saved photos or videos.

From a live video thumbnail, choose **Extract an image** to seek to a moment and save its decoded frame as a PNG. On Android 10 and later the PNG is stored in the phone gallery under Pictures/GBCamera Manager; on older Android versions it is stored in the app's private Pictures folder. It retains the colors encoded in the MP4 and is not added to the app's editable Game Boy photo database.

An alternative for future offline export would store raw frames and timestamps, interpolate their grayscale values before applying a palette, and use the next captured frame to calculate intermediate images. That requires more storage and at least one frame of look-ahead; converting the result back to only four levels would also discard intermediate shades. The current MP4 stores palette-colored video, not raw frames, so its palette and blend cannot be changed afterwards.

Debug and release builds use the same application ID (`com.mraulio.gbcameramanager`) so that a development APK can update the installed app without removing its data. Android requires the APK to be signed with the same certificate as the installed app. When release signing is configured, both builds use that key; otherwise they use the local debug key.

The GitHub release workflow requires a persistent release keystore in the `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` secrets. It will not publish a release using the runner's temporary debug key.

Google Drive upload requires a Google Cloud project with the Drive API enabled, an OAuth consent screen (including the account as a test user while in testing), and an Android OAuth client registered for the application ID and signing certificate SHA-1. Register the appropriate certificate for each key, including the Play app-signing certificate if applicable. Run `gradlew.bat :app:signingReport` on Windows with the Android SDK configured to find the package and SHA-1. See Google's [authorization setup](https://developer.android.com/identity/authorization). A code change alone cannot create or authorize this Cloud configuration.

## Libraries used
* [Gameboycameralib](https://github.com/KodeMunkie/gameboycameralib) to decode images, modified to work on Android and adapted to my needs.
* Serial communication: [https://github.com/mik3y/usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android).
* [Color picker](https://github.com/QuadFlask/colorpicker).
* [UnicodeExifInterface](https://github.com/ddyos/UnicodeExifInterface) to save Unicode chars in the User Comments Exif tag. Modified for recent Android APIs.
  
## Special thanks
* [Raphaël Boichot](https://github.com/Raphael-Boichot), for testing, French translations and help implementing some of his great projects as features, such as the [Printer Paper Simulation](https://github.com/Raphael-Boichot/GameboyPrinterPaperSimulation) and the [Arduino interface](https://github.com/Raphael-Boichot/PC-to-Game-Boy-Printer-interface) to print on real Game Boy Printer hardware. 
* [Andreas Hahn](https://github.com/HerrZatacke), for inspiration on his [Game Boy Camera Gallery](https://github.com/HerrZatacke/gb-printer-web), [base palettes](https://www.npmjs.com/package/gb-palettes), German translation and many constructive talks about the Game Boy Camera and compatibility with his gallery.
* [Lesserkuma](https://github.com/lesserkuma), for the great help with the [GBxCart communication protocol](https://github.com/lesserkuma/FlashGBX/blob/master/FlashGBX/hw_GBxCartRW.py) needed, sharing a [reduced version of the Python code](https://github.com/Mraulio/GBCamera-Android-Manager/blob/main/resourcesGithub/gbxcartrw_gbcamera.py) and guiding me through some issues I encountered.
* [Rafael Zenaro](https://github.com/zenaro147), for the Brazilian Portuguese translations and printing tests on real hardware.
* The [Game Boy Camera Club Discord](http://gameboy.camera) community for their continued support and inspiration on the amazing projects they create.
* [KuestenKeks](https://github.com/KuestenKeks), for German translation and feedback.

## License
As the project uses different libraries with different licenses I'll try to adapt it. Please contact me if there is any problem.
* Everything under the folder [gameboycameralib](https://github.com/Mraulio/GBCamera-Android-Manager/tree/main/app/src/main/java/com/mraulio/gbcameramanager/gameboycameralib) is licensed under [APGL](https://www.gnu.org/licenses/#AGPL).
* The modified [UnicodeExifInterface](https://github.com/Mraulio/GBCamera-Android-Manager/tree/main/app/src/main/java/com/mraulio/gbcameramanager/utils/UnicodeExifInterrace.java) is licensed under [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
* Everything else, including my own work is [MIT Licensed](https://opensource.org/license/mit/).

## Contact
You may find me in my Instagram account [@gbcameroid](https://www.instagram.com/gbcameroid/) and on the [Game Boy Camera Club Discord](http://gameboy.camera) as @Mraulio. There is a dedicated forum channel in the Discord server to this app. Feel free to reach out.

## Some useful info
  * [Gameboy 2BPP Graphics Format](https://www.huderlem.com/demos/gameboy2bpp.html) info.
  * Some info on the deleted images [here](https://www.insidegadgets.com/2017/07/11/learning-about-gameboy-camera-saves-and-converting-stored-images-to-bitmap/).
  * More info on deleted images and order in the sav [here](https://github.com/Raphael-Boichot/Inject-pictures-in-your-Game-Boy-Camera-saves#part-1-injecting-custom-pictures-into-the-save).
  * [Structure of the Game Boy Camera Save Data](https://funtography.online/wiki/Structure_of_the_Game_Boy_Camera_Save_Data)

## Live camera screenshots

![Live preview with the framing grid, automatic exposure status and capture controls](docs/screenshots/live-camera.png)

The status values are from one real capture session and vary with the scene, exposure and reader speed.

![Live palette picker showing the available four-color palettes](docs/screenshots/live-camera-palettes.png)

Palette selection updates the preview on the next captured frame. While recording, each incoming frame uses the palette selected at that moment.

![Live camera settings panel with automatic exposure, microphone and temporal effect controls](docs/screenshots/live-camera-settings.png)
