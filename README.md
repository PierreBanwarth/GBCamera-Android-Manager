# GBCamera Android Manager

[![Release](https://img.shields.io/github/v/release/PierreBanwarth/GBCamera-Android-Manager)](https://github.com/PierreBanwarth/GBCamera-Android-Manager/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%206.0%2B-3DDC84?logo=android)](https://github.com/PierreBanwarth/GBCamera-Android-Manager/releases/latest)
[![APK](https://img.shields.io/badge/download-APK-E91E63?logo=github)](https://github.com/PierreBanwarth/GBCamera-Android-Manager/releases/latest)

**Turn a Game Boy Camera cartridge and an Android phone into a digital camera.** Plug the cartridge into a USB reader, open the app, and see the 1998 M64282FP sensor live on your phone — then shoot photos, record videos, and edit everything with authentic palettes.

<table>
<tr>
<td width="62%" valign="top">

### The 1998 sensor, live on your phone

- **Shoot photos and videos** through the real Game Boy Camera sensor — exposure, gain, contrast and dithering, all adjustable live.
- **57 authentic palettes** and a gallery that lives in your pocket: every photo also lands in your phone's gallery automatically.
- **Publish to the community gallery** — photos AND videos, no account, straight from the app.
- **No reader at hand?** Your phone camera becomes a simulated Game Boy Camera, exposure model included.

**[Download the APK](https://github.com/PierreBanwarth/GBCamera-Android-Manager/releases/latest)** — Android 6.0+, no store, no account. Install it over an existing copy: your photos and settings are kept. The app checks for new releases by itself and offers the update.

</td>
<td width="38%" align="center" valign="middle">

<a href="https://github.com/PierreBanwarth/GBCamera-Android-Manager/releases/latest"><img src="assets/download-qr.svg" alt="Game Boy-styled QR code pointing to the latest release" width="360"></a>

**Point your phone camera here**<br>to grab the latest release

</td>
</tr>
</table>

| Live camera | Gallery | Photo viewer |
|:---:|:---:|:---:|
| ![Live camera](screenshots/live-camera.png) | ![Gallery](screenshots/gallery.png) | ![Photo viewer](screenshots/photo-viewer.png) |

**[![Live camera demo video](screenshots/demo.gif)](docs/video/demo.mp4)** — 14 seconds of the live camera in action (animated preview; click for the full-resolution video with sound).

| Palettes | Frames |
|:---:|:---:|
| ![Palettes](screenshots/palettes.png) | ![Frames](screenshots/frames.png) |

## What you can do

- **Shoot live:** view the sensor, adjust exposure and other image settings, choose a palette or dither pattern, and use an optional framing grid or phone torch.
- **Shoot hands-free:** pair an Insta360 Flow stabilizer over system Bluetooth and enable it in Settings — its shutter takes photos (or starts and stops video) and its zoom wheel steps the phone-camera zoom.
- **Record video:** save an MP4 with capture timestamps, optionally with microphone audio. Recordings keep every captured frame with its capture timestamp; the live-view temporal effects stay on the preview and are never baked into the file.
- **Manage photos:** import cartridge images, edit palettes and frames, create animations and HDR images, share, export and back up your gallery. New photos and imports also land in the phone's gallery (Google Photos) automatically.
- **Publish to the community:** send one post — a collection of up to 6 media (photos and live videos) — to the public community gallery, with an optional title and voluntary pseudo; each photo keeps its own palette credit. Compose it from the media viewer (the viewed photo or video is item 1, add more with the *Add media* button, swipe the draft and remove items) or publish the multi-selected media from the gallery grid in one gesture. Browse the community posts in the Community screen: each post's media swipe like an Instagram carousel, videos autoplay muted and looping and only the page you're on plays, and tapping one toggles its sound. Like the posts and delete your own with the stored delete token. See [the community gallery section](#the-community-gallery) for the full picture.
- **Work with hardware:** use GBxCart, [Arduino Printer Emulator](https://github.com/mofosyne/arduino-gameboy-printer-emulator), compatible serial readers and a Game Boy Printer.
- **Extract a video image:** seek to a frame and save a PNG to the phone.

Photos and live videos share one newest-first gallery grid. Video frames are encoded with the active palette; when the optional raw-frame archive is enabled, a saved video can be re-encoded with another palette from the video editor. Extracted PNGs retain the encoded colors and are not editable Game Boy photos in the app.

## The community gallery

Everything you publish lands on a public web page — **[the GB Camera Community Gallery](https://pierrebanwarth.github.io/gbcamera-gallery/)** — that anyone can browse, no app needed.

**What is a post?** Up to 6 media — photos and/or live videos — published together in one gesture, plus an optional title and a voluntary pseudo (empty stays anonymous — there is no account anywhere in the loop). Each photo keeps its own palette as credit, so a post shows which palettes shot it. A post is deletable as a whole from *Community → My photos* with the delete token stored in your app.

**Publishing takes one gesture.** In your gallery, long-press to select photos and videos, then *Publish selection*: the whole selection becomes a single post. From the media viewer, the publish button opens a compose sheet: the viewed photo or video is item 1 of the draft, *Add media* appends more photos and live videos from your gallery (up to 6, with page dots and a remove button per item), and one tap on *Publish* sends the whole draft as one post. A toast confirms; nothing pops up.

**The site reads like a feed, not a network.** One strict chronological feed — no algorithm, no "top" or "featured" anywhere. Each post's media swipe like an Instagram carousel (with page dots on multi-media posts); videos autoplay muted and looping while their page is on screen, only the page you're on plays, and tapping one toggles its sound. Anyone can like with a heart or copy a post's link; likes never reorder anything.

**You stay in control.**

- Every post you publish is stored in your app under *Community → My photos*, with a private delete token — deleting your post needs no account and no moderator.
- Your photos are mirrored to your phone's gallery (Google Photos) as you take them, so nothing lives only on the website.
- The gallery is actively moderated: offensive posts are removed from the public feed (publishing is opt-in, per photo, explicit consent every time).

**Behind the scenes:** posts are stored by a small self-hosted collector, and the public gallery is a static page — no tracking, no analytics on visitors, and the app's telemetry is strictly opt-in.

## Getting started

1. Connect the Game Boy Camera cartridge to a supported USB reader and connect it to your Android phone.
2. Open **Camera** in the side menu and grant USB permission if prompted. A fresh launch opens the camera automatically; without a reader plugged in it runs on the phone camera as a simulated source.
3. Use the controls above the preview for the framing grid, the dither pattern and the edge mode. Adjust exposure with the slider right under the photo/video/panorama selector, pick a palette, and open **Settings** for gain, output voltage, contrast, selfie sensitivity (phone camera), the temporal effect, bright-light dither, automatic adjustment and the log copy.
4. Tap the white shutter for a photo, or the red shutter to start and stop video recording. Enable the microphone in **Settings** before recording if you want sound. The clock button next to the shutter controls the self-timer (crossed clock: off).
5. Open **Gallery** (its button shows the last photo taken) to view photos and live videos, edit photos or extract an image from a video, or the **Community** button beside it to browse the community gallery.

Capture speed depends on exposure, the reader and USB transfer. The framing grid is only an overlay and does not appear in saved media.

## Requirements

- An Android phone (6.0 or newer) with USB OTG.
- A Game Boy Camera cartridge and a supported USB reader: GBxCart RW, GBFlash, Game Bub, Joey Jr (LK firmware), GB Operator, or a generic serial adapter. The live camera needs reader firmware **L16 or newer** and, on GBxCart RW, a physically connected **CLK pin** — the same rule as FlashGBX.
- No reader at hand? The app runs on the phone camera as a simulated Game Boy Camera source, exposure model included.

Full reader details, firmware rules and the feature matrix live in the [technical documentation](docs/TECHNICAL.md).

## Download and updates

Grab the signed APK from the [latest release](https://github.com/PierreBanwarth/GBCamera-Android-Manager/releases/latest) — or scan the Game Boy QR code at the top of this page — and install it over your existing copy: your photos and settings are kept. The app checks for new releases when it opens and offers the download when one is available. See the [changelog](CHANGELOG.md) for what changed.

## Background

This project builds on Mraulio's original Game Boy Camera gallery and cartridge manager, created as a final study project. This development repository adds a direct, phone-sized live camera workflow around the Game Boy Camera sensor. The upstream [releases](https://github.com/Mraulio/GBCamera-Android-Manager/releases) describe the original application; features here may not be present there. For the original gallery workflows, see the upstream [wiki](https://github.com/Mraulio/GBCamera-Android-Manager/wiki/Gallery).

For the deep details — reader protocols, the auto-exposure controller, recording pipeline, calibration, build and test tooling — see the [technical documentation](docs/TECHNICAL.md).

## Special thanks

* [Raphaël Boichot](https://github.com/Raphael-Boichot), for testing, French translations and help implementing some of his great projects as features, such as the [Printer Paper Simulation](https://github.com/Raphael-Boichot/GameboyPrinterPaperSimulation) and the [Arduino interface](https://github.com/Raphael-Boichot/PC-to-Game-Boy-Printer-interface) to print on real Game Boy Printer hardware.
* [Andreas Hahn](https://github.com/HerrZatacke), for inspiration on his [Game Boy Camera Gallery](https://github.com/HerrZatacke/gb-printer-web), [base palettes](https://www.npmjs.com/package/gb-palettes), German translation and many constructive talks about the Game Boy Camera and compatibility with his gallery.
* [Lesserkuma](https://github.com/lesserkuma), for the great help with the [GBxCart communication protocol](https://github.com/lesserkuma/FlashGBX/blob/master/FlashGBX/hw_GBxCartRW.py) needed, sharing a [reduced version of the Python code](https://github.com/Mraulio/GBCamera-Android-Manager/blob/main/resourcesGithub/gbxcartrw_gbcamera.py) and guiding me through some issues I encountered.
* [Rafael Zenaro](https://github.com/zenaro147), for the Brazilian Portuguese translations and printing tests on real hardware.
* The [Game Boy Camera Club Discord](http://gameboy.camera) community for their continued support and inspiration on the amazing projects they create.
* [KuestenKeks](https://github.com/KuestenKeks), for German translation and feedback.

## License

As the project uses different libraries with different licenses I'll try to adapt it. Please contact me if there is any problem.

* Everything under the folder [gameboycameralib](https://github.com/Mraulio/GBCamera-Android-Manager/tree/main/app/src/main/java/com/mraulio/gbcameramanager/gameboycameralib) is licensed under [AGPL](https://www.gnu.org/licenses/#AGPL).
* The modified [UnicodeExifInterface](https://github.com/Mraulio/GBCamera-Android-Manager/tree/main/app/src/main/java/com/mraulio/gbcameramanager/utils/UnicodeExifInterrace.java) is licensed under [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
* Everything else, including my own work is [MIT Licensed](https://opensource.org/license/mit/).

## Contact

You may find me in my Instagram account [@gbcameroid](https://www.instagram.com/gbcameroid/) and on the [Game Boy Camera Club Discord](http://gameboy.camera) as @Mraulio. There is a dedicated forum channel in the Discord server to this app. Feel free to reach out.
