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

### Itération 2 — A2 : install_id + modèle complet côté serveur
- Constat : la table reports déployée n'a pas de colonne install_id et
  android_model ne contient que le modèle (pas le constructeur) — impossible
  de relier un rapport à une installation télémétrie.
- Correctif : migration ALTER TABLE reports ADD COLUMN install_id (exécutée
  au démarrage si absente), store_report stocke install_id et
  "manufacturer model" dans android_model ; /admin/reports gagne une colonne
  Install (8 premiers caractères, UUID complet en title) ; page rapport :
  carte Install ; le download contient l'install_id (JSON brut conservé).
- Vérification : pytest 32 verts (assertions install_id liste + carte +
  download) ; déployé CT 200, service actif, healthz ok, /admin/reports
  rend la colonne (migration OK — le rapport Fairphone existant #1 a la
  colonne vide, normal, il date d'avant A1).
- Temps : ~25 min.

### Itération 3 — A3 : panneau « Sensor ratio estimates » sur /admin/photos
- Constat : impossible d'estimer le ratio de sensibilité par modèle — les
  événements photo_captured ont install_id + exposures, les rapports ont
  install_id + modèle, rien ne reliait les deux côté admin.
- Correctif : storage.install_models() (modèle le plus récent par install,
  via la table reports) ; _photo_stats collecte sensor_ratios par install
  (exposition GB demandée / exposition téléphone intégrée, fallback auto
  et exposition nulle exclus) ; panneau sur /admin/photos : modèle,
  installs, photos, médiane, moyenne, plage — affiché à partir de 5 photos
  par modèle, avec note défaut app 8.0 arrière / 4.0 selfie.
- Vérification : pytest 34 verts (2 nouveaux tests : panneau complet +
  seuil non atteint) ; déployé CT 200, service actif, healthz ok,
  /admin/photos rend la page.
- Temps : ~20 min.

### Itération 4 — B4 : build release + CI vérifiés (aucun correctif)
- Constat : assembleRelease vert (versionCode 41 / 1.9.1) ; CI GitHub verte
  (dernière run v1.8.1, elle refuse de signer en debug si les secrets
  manquent). MAIS aucun keystore de release sur ce PC : l'APK local
  app-release.apk est signé avec la clé debug — pas diffusable tel quel.
- Correctif : aucun code cassé. Pour diffuser la 1.9.1 : pousser le tag
  v1.9.1, la CI produit l'APK signé et la GitHub Release. Action laissée
  à Pierre (décision de publication, pas faite par la boucle).
- Vérification : gradlew assembleRelease exit 0, output-metadata versionCode
  41 ; API GitHub Actions : 5 dernières runs toutes "success".
- Temps : ~10 min.

### Itération 5 — B5 : TODO/FIXME restants (documentés, aucun correctif)
- Constat : 19 TODO/FIXME restants dans le code Android, tous dans
  utils/UnicodeExifInterface.java — copie vendorisée de l'ExifInterface
  d'AOSP (les TODO sont ceux de Google : b/142218289, gestion OOM, WebP…).
- Décision : code vendored, hors périmètre de la boucle (interdiction de
  refactoring) et ce ne sont pas nos bugs. Documenté ici, rien à traiter.
- Vérification : grep sur app/src/main/java → 19 occurrences, toutes dans
  ce seul fichier.
- Temps : ~5 min.

### Itération 6 — B6 : garde-fous d'état PanoramaController + drapeau vidéo
- Constat (audit par agent enfant de LiveCameraRecording, PanoramaSession,
  PanoramaController et leurs usages dans UsbSerialFragment) : pas de crash
  direct, mais un requestCapture qui arme la caméra dans une session
  annulée/pause/terminée si la demande retombe après cancel/finish ; trois
  chemins session-null qui laissent captureRequesting=true à vie (obturateur
  désactivé pour toujours) ; pause() qui peut s'exécuter en pleine capture ;
  le drapeau gbxCartRecordingActive qui reste true quand l'enregistrement
  est détruit ; posts d'orientation exécutés après close().
- Non corrigé (documenté) : les 17 champs de vue statiques de
  UsbSerialFragment fuient l'Activity détruite tant que l'écran n'est pas
  revisité — mais les nuller exigerait des garde-fous sur ~40 sites
  asynchrones (refactoring interdit par la boucle ; risque de NPE pire que
  le leak borné pour un APK diffusé). Idem pour le code mort de recyclage
  dans LiveCameraRecording.onFrame(Bitmap).
- Correctif : re-validation STATE_READY avant armement + markFrameFailed du
  frame orphelin ; captureRequesting=false sur les trois retours anticipés
  session-null ; pause() bloqué si capture en vol ; gbxCartRecordingActive
  reset à la destruction de l'enregistrement ; closed-check dans les deux
  posts d'orientation.
- Vérification : assembleDebug + testDebugUnitTest verts ; APK réinstallé
  sur le téléphone (adb install -r, Success).
- Temps : ~25 min.

### Itération 7 — B7 : z-order settings sheet vs rangée de boutons (non confirmé)
- Constat : vérifié le layout et le reparentage dynamique. Portrait : le
  sheet est inclus dans livePreviewFrame (FrameLayout, Gravity.BOTTOM,
  hauteur plafonnée à 220dp par un OnLayoutChangeListener) — la barre de
  modes et la rangée d'obturateur sont des voisines SOUS le stage dans un
  LinearLayout vertical : le sheet ne peut pas les recouvrir ni avaler
  leurs taps. Paysage : le sheet est déplacé dans liveSettingsColumn, une
  colonne dédiée entre preview et boutons. Pas de chevauchement possible.
- Décision : backlog disait « corrige seulement si confirmé » — non
  confirmé, aucun changement.
- Vérification : lecture de fragment_usb_serial.xml (inclusion dans
  livePreviewFrame) + applyLiveViewLayoutOrientation (moveView portrait/
  paysage) dans UsbSerialFragment.
- Temps : ~10 min.

### Itération 8 — C8 : histogrammes mean/std séparés torche on/off
- Constat : les photos au flash (torche) et sans lampe étaient mélangées
  dans les mêmes histogrammes de luminosité et contraste — une population
  écrase l'autre et la lecture est faussée.
- Correctif : _photo_stats collecte mean_by_torch / std_by_torch (on/off,
  uniquement les photos ayant un champ torch) ; /admin/photos affiche deux
  panneaux « torch on vs off » seulement quand les deux populations
  existent (sinon rien ne change pour les installations tout-lecteur).
- Vérification : pytest 35 verts (API counts + rendu page) ; déployé CT 200,
  service actif, healthz ok, /admin/ 401 attendu.
- Temps : ~15 min.

### Itération 9 — C9 : /admin/events filtrable par install + modèle affiché
- Constat : impossible de suivre les événements d'une installation précise
  (un utilisateur Discord) ni de savoir à quel modèle d'appareil elle
  correspond depuis la page events.
- Correctif : list_events accepte install_id (clause WHERE combinable avec
  event_name) ; /admin/events : champ « Install ID » dans le formulaire de
  filtre, cellule install cliquable (lien vers la vue filtrée, UUID en
  title), modèle d'appareil affiché sous l'install quand un rapport l'a
  relié.
- Vérification : pytest 36 verts (filtre install seul, modèle affiché,
  exclusion de l'autre install) ; déployé CT 200, actif, healthz ok, le
  champ Install ID est rendu sur la page en ligne.
- Temps : ~15 min.

### Itération 10 — C10 : reconnexion SSE du live dashboard après redéploiement
- Constat : la reconnexion en elle-même marchait (EventSource natif + retry:
  5000 côté serveur + heartbeat 20s anti-Cloudflare) MAIS les compteurs et
  le graphe horaire dérivaient après une coupure : les événements publiés
  pendant l'absence du flux n'étaient jamais rattrapés.
- Correctif : source.onopen appelle loadSummary() + loadHourly() à chaque
  (re)connexion — les compteurs se re-synchronisent depuis le serveur dès
  que le flux revient.
- Vérification : pytest 36 verts ; déployé CT 200, actif, healthz ok ;
  test de bout en bout via l'URL publique (healthz ok, /admin/ 401
  attendu).
- Temps : ~10 min.

## Résumé de la boucle #2

1. A1 (fait en début de boucle) : install_id à la racine du rapport de
   diagnostic — la clé de corrélation install <-> modèle existe.
2. A2 : /admin/reports liste l'install et le modèle complet ; la page
   rapport affiche une carte Install ; migration SQLite automatique.
3. A3 : panneau « Sensor ratio estimates » sur /admin/photos — ratio
   exposition GB / exposition téléphone par modèle (≥5 photos), avec la
   note défaut 8.0 / 4.0 selfie.
4. B4 : assembleRelease vert (versionCode 41 / 1.9.1), CI GitHub verte ;
   l'APK local est signé debug — pour diffuser : pousser le tag v1.9.1,
   la CI produit l'APK signé (action laissée à Pierre).
5. B5 : les 19 TODO restants sont tous dans UnicodeExifInterface.java
   (copie vendorisée AOSP) — documentés, non traités.
6. B6 : garde-fous PanoramaController (capture dans session morte,
   obturateur bloqué à vie, pause en pleine capture, posts après close) ;
  le leak des vues statiques d'UsbSerialFragment est documenté mais
   nécessiterait un refactoring interdit par la boucle.
7. B7 : le sheet de réglages ne peut pas recouvrir les boutons (vérifié
   layout portrait + paysage) — non confirmé, aucun changement.
8. C8 : histogrammes mean/std séparés torche on/off quand les deux
   populations existent.
9. C9 : /admin/events filtre par install ID et affiche le modèle —
   suivre un utilisateur Discord précis est possible.
10. C10 : les compteurs du live dashboard se re-synchronisent à chaque
    reconnexion SSE ; tout est poussé sur origin main.

Backlog vide. Aucune itération échouée. Tout est vert : builds app,
36 tests serveur, service en ligne (healthz ok, admin 401 attendu).

### Itération 11 — Relance du prompt boucle #2 : passe de contrôle (aucun écart)
- Constat : le prompt de la boucle #2 a été reposte ; le backlog était déjà
  traité (itérations 1-10). Passe de contrôle complète plutôt qu'un rejeu.
- Vérifications : dépôt propre et poussé (1791baa) ; aucun drift de
  déploiement (md5 identiques local / CT 200 pour main.py et storage.py) ;
  service actif, healthz ok ; DB migrée (colonne install_id présente).
- Données réelles : 17 photos, toutes de l'install f8839706 (Fairphone FP4,
  actif ce soir en v1.9.0) ; les événements v1.9.0 n'émettent pas encore
  phone_exposure_us/torch (champs 1.9.1+) et l'unique rapport existant
  précède A1 — les panneaux ratio et la corrélation install↔modèle
  s'alimenteront dès la première utilisation de la 1.9.1.
- Décision : backlog vide au sens de la règle d'arrêt, aucune correction
  nécessaire. Boucle close après vérification.
- Temps : ~10 min.
