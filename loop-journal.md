# Journal — Boucle d'amélioration nocturne #2

Début : 17/12/2026, après la 1.9.1 (versionCode 41).

## Itérations

### Itération 1 — A1 : install_id dans le rapport de diagnostic (app)
- Constat : le serveur ne peut pas relier un rapport (modèle d'appareil) aux
  événements télémétrie (install_id) — clé manquante pour estimer les ratios
  par modèle.
- Correctif : champ install_id à la racine du rapport, rempli via
  Telemetry.installIdOrNull() (null si télémétrie désactivée, aucun ID
  généré pour les non-consentants).
- Vérification : assembleDebug + testDebugUnitTest verts ; APK réinstallé.
- Temps : ~10 min.
