# Presentation « Retour d'experience Mistral »

Support de la conference **retour d'experience Mistral** : un deck HTML autonome
qui raconte le developpement de GBCamera Android Manager avec un agent Mistral.

## Consulter le deck

- En local : double-clic sur `index.html` (aucun serveur requis).
- En ligne : https://pierrebanwarth.github.io/GBCamera-Android-Manager/
  (publiee par le workflow GitHub Pages `.github/workflows/presentation-pages.yml`,
  qui deploie le contenu de `presentation/`).

## Raccourcis clavier

| Touche | Action |
|--------|--------|
| `F` | Plein ecran |
| Fleches | Naviguer entre les slides |
| `N` | Notes presentateur |
| `P` | Palettes |

## Details du deck

- Les photos Game Boy Camera affichees sont **re-rendues dans la palette active**,
  avec la meme mecanique que la galerie de l'application (donnees 2bpp embarquees
  dans `img/photos.js`, aucun fichier image fixe).
- Le QR code du slide titre pointe vers la **release GitHub** de l'application.

## Regeneration des ressources (`tools/`)

- `tools/extract_photos.py` : re-extrait les photos depuis la base de l'app sur le
  telephone via adb et regenere `img/photos.js` (+ PNG de reference dans
  `img/photos_raw/`, non versionnes).
- `tools/extract_telemetry.py` : regenere `js/telemetry.js` depuis un export de la
  base du collecteur (`GET /admin/export/database`, fichier `collector.sqlite3`
  place dans `img/photos_raw/` ou `~/Downloads`). Le slide « Le tableau de bord »
  affiche ces vraies donnees via `js/gbcharts.js`.
- `tools/make_icon_kit.py` : regenere le kit d'icones Y2 (icone Android, favicons
  du site, icone du deck `img/icon-512.png`).

Les scripts necessitent Python avec Pillow et adb (sauf `extract_telemetry.py`,
Python standard suffit).

- `js/gbcharts.js` : lib de graphiques SVG zero dependance (histogramme, barres,
  sparkline, palettes). Les couleurs passent par les variables CSS du theme :
  changer de palette re-skinne les graphiques. Concue pour etre reutilisee par
  les pages admin du collecteur.
