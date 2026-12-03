# GBCamera Android Manager
Turn your Game Boy Camera and an Android phone into a digital camera: preview the sensor live through a [GBxCart](https://www.gbxcart.com/), take photos, record videos, and explore your images in the gallery. The app also imports existing cartridge photos and supports the original gallery and printer workflows.

## What you can do

- **Shoot live:** view the sensor, adjust exposure and other image settings, choose a palette or dither pattern, and use an optional framing grid or phone torch.
- **Record video:** save a 15 fps MP4, optionally with microphone audio and temporal effects.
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

## Building

Clone this repo, prepare [Android Studio](https://developer.android.com/studio) and open the project. You can test the app in the emulator or build it (you need the adequate Android SDK) and get the apk file. You may need to modify _AppDatabase.java_ file and delete the _autoMigrations_ annotation.

### Updating the existing development app on Windows

With Java 17, the Android SDK and an authorized ADB connection, run `powershell -ExecutionPolicy Bypass -File .\scripts\update-phone.ps1` from the repository root. If more than one device is connected, pass `-Device <adb serial>` from `adb devices`. The command builds the current working tree and updates only the already installed, enabled `com.mraulio.gbcameramanager.isolatedtest` debug app, then compares the installed APK checksum with the build. It never uninstalls an app or installs a missing one. Android rejects an update signed with a different key or with an incompatible version code; keep the original debug keystore and do not uninstall to work around that error. The original, differently signed application is not modified.

An in-place update normally preserves app data, but it is not a backup: keep independent backups, particularly before database migrations, and avoid updating while a recording is in progress. This command is manual and does not watch files or automatically retry a failed update.

## Importing PHOTO! rolls
PHOTO! keeps the current roll in camera RAM and up to seven saved rolls in flash, after the 128 KiB program ROM. Use **Read RAM** for the current roll and **Dump Full PHOTO! ROM** for the seven flash slots; import the images from each operation separately. The full ROM dump and all seven 128 KiB slot files are kept in the PHOTO ROM Dumps folder, even when a slot is not recognized. If no saved slots are detected, check the cartridge's physical switch and compare the dump with PHOTO!'s Flash Storage menu.

Save decoding and Drive uploads run in the background.

## Live camera and video

While the live camera is running, **Record video** starts a 15 fps MP4 and **Stop recording** saves it. Videos are silent by default. To include sound from the phone's microphone, enable **Record sound with phone microphone** in Settings before recording and allow microphone access when Android asks. The setting is captured at recording start. If access is denied, disable the option to record a silent video; microphone errors are reported rather than silently saving without sound. The microphone stops when recording stops or the camera is left.

Capture remains asynchronous: timestamps use the monotonic clock when the serial frame has arrived, while the video worker samples the most recent captures at fixed intervals. When there is no new capture it holds the last picture; captures faster than the output rate can fall between output samples. The video starts with its first capture and stops at the requested time, without waiting for another camera frame. Microphone capture starts after that first frame on a separate worker and is encoded as AAC. Audio sample timing uses the audio device's boot-time timestamp when available, otherwise an estimate based on the first read; its offset relative to the first video frame is preserved when the tracks are muxed. Startup can therefore contain a short silent interval, and device buffering and timestamp support can affect synchronization accuracy. Encoding, muxing and export run off the capture thread; a full capture queue or an encoder more than two seconds behind fails the recording visibly. The FPS shown on screen is the measured capture rate, not the output rate. On Android 10 and later, recordings are saved to Movies/GBCamera Manager for the phone's media gallery, with an additional copy in the configured export folder if there is one. On older Android versions, recordings use the configured folder or the app's private Movies directory, which other gallery apps may not display.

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

## Some images from the app.
<img src="https://github.com/Mraulio/GBCamera-Android-Manager/assets/12874082/6505c36b-e362-415f-808a-cd4336169fd6" width="300"/>
<img src="https://github.com/Mraulio/GBCamera-Android-Manager/assets/12874082/b62c64bc-7aab-4994-ad5d-6dbaca2dc897" width="300"/>
<img src="https://github.com/Mraulio/GBCamera-Android-Manager/assets/12874082/b736c120-2356-4c3f-8794-96e899de6f5c" width="300"/>
<img src="https://github.com/Mraulio/GBCamera-Android-Manager/assets/12874082/1ba70428-4c9e-44d4-be32-3f6e6ce4fe9e" width="300"/>
<img src="https://github.com/Mraulio/GBCamera-Android-Manager/assets/12874082/da646099-3b16-4b01-9c1d-68e0fdc930de" width="300"/>
<img src="https://github.com/Mraulio/GBCamera-Android-Manager/assets/12874082/9e3e6a9d-5a51-471c-8494-04ec1e7eceb4" width="500"/>
<img src="https://github.com/Mraulio/GBCamera-Android-Manager/assets/12874082/be8eca44-7457-4941-b4dd-25fa205657f1" width="300"/>
<img src="https://github.com/Mraulio/GBCamera-Android-Manager/assets/12874082/434dd961-c4e7-4fa5-8538-ffee7986397a" width="300"/>
<img src="https://github.com/Mraulio/GBCamera-Android-Manager/assets/12874082/64a951cd-0ff5-414d-83cb-d860be1ae3f7" width="300"/>
