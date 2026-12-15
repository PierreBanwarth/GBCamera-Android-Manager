# Audit des couleurs en dur — GBCamera-Android-Manager (12 déc.)

Contexte : migration MD3 jour/nuit. Caméra live = noir permanent (décision actée).

## Corrigé ce tour
| Fichier | Avant | Après | Rôle |
|---|---|---|---|
| fragment_usb_serial.xml l.300 | `#32E3E3E3` | `?attr/colorSurfaceVariant` | panneau PicNRec/Pico (invisible sur cream en jour) |
| fragment_usb_serial.xml l.445 | `#D5D5D5` | `?attr/colorSurfaceVariant` | aperçu ivPicNRecPreview |
| fragment_usb_serial.xml l.582 | `#D5D5D5` | `?attr/colorSurfaceVariant` | aperçu ivPicoGbSerialLastPreview |
| image_main_dialog.xml l.164 | `#D5D5D5` | `?attr/colorSurfaceVariant` | gridViewFra (grille frames visionneuse) |
| fragment_usb_serial.xml gridView | `#D5D5D5` | `?attr/colorSurfaceVariant` | fait au tour précédent |

Vérifié FP4 : USB Serial nuit homogène (`build/look-md3-usbserial-night3.png`), jour OK. Téléphone remis en mode jour.

## Zone caméra live — INTouchable (noir permanent)
- fragment_usb_serial.xml : l.592 `#FF000000` (conteneur live), l.669 `#000000` (preview), l.688/705/713 textColor gris/blanc, l.780/823/862 tint blanc (icônes), item_live_spinner `#FFFFFFFF`, live_camera_settings `#F2252525`.
- LiveFramingGrid.java (grille de cadrage dessinée).

## Sémantique — à garder
- rgb_dialog.xml : rouge/vert/bleu purs (canaux R/V/B des seekbars) — fonctionnel.
- PaperUtils.java `#AAAAAA/#555555/#000000` : valeurs de la palette Game Boy, données pas UI.
- PanoramaCanvasComposer `0xFF000000` : opération alpha, pas une couleur UI.
- PicoGbSerialCommands / UnicodeExifInterface `0xFFFFFFFF` : masques bits/CRC.
- tags_dialog.xml `#9FDDA2` / `#DAA3A3` : pastels ajouter/retirer tag, lisibles dans les 2 modes. Harmonisation possible plus tard (faible priorité).
- GbStorageSyncManager `#B45309/#166534/#6B7280` : statuts sync ambre/vert/gris, OK 2 modes.

## USB Serial — 10 backgroundTint d'action (à décision)
l.107 D64141, l.135 008C4F, l.169 B26A00, l.211 804F4F, l.225 4E77BF, l.236/271/566 4EBF52, l.246/573 D64141/D64141, l.261 C34646.
Boutons d'action reader (save, read, delete sav, add images, import/clear buffer), plupart `visibility=gone` par défaut. Sémantiques (vert=pos, rouge=destructif) mais palette saturée héritée MDC. Options : centraliser dans colors.xml (zéro changement visuel) ou aligner sur une sémantique MD3. Fonctionnellement OK en jour ET nuit (tons moyens saturés).

## Reste — chantier Galerie + visionneuse jour/nuit (todo md3-gallery)
- fragment_gallery.xml l.36 `#F8B5CA` (texte rose).
- frames_row_items.xml `#C7D3D5` x2.
- FramesFragment.java l.668-669 `#C7D3D5` / `#8C97B3` (sélection).
- gallery_panorama_tile.xml `#B0000000` (scrim sur image — OK les 2 modes, à trancher).
- big_image_dialog.xml etImageName `textColor=@color/black` + fond blanc Java (BigImageDialog l.131) : lisible dans les 2 modes (texte noir sur blanc), mais contredit le jour/nuit — à harmoniser avec la visionneuse.

## Reste — chantier Palettes (todo md3-harmonize)
- palette_grid_item.xml l.11 strokeColor `#1F161C2E` (navy 12 % : quasi invisible en nuit).
- CustomGridViewAdapterPalette.java l.87-91 : notSelected `#FFFFFF`, selectedImage `#008577`, selectedFrame `#E58A2B`, sameSelectedPalette `#AE4F4F`, defaultStroke `#1F161C2E`. À passer en couleurs de thème + état (selected vs not) jour/nuit.
