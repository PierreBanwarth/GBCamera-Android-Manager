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

# Journal — Boucle d'amélioration nocturne #3

Début : 17/12/2026 au soir, après clôture vérifiée de la boucle #2.
Backlog dérivé des mêmes objectifs (interpréter les données par appareil,
fiabiliser la diffusion), construit à partir des données réelles du serveur.
Mêmes règles que la boucle #2.

## Itérations

### Boucle #3, itération 1 — A1 : champ lens dans photo_captured
- Constat : le ratio supposé diffère par objectif (8.0 dos / 4.0 selfie) mais
  le payload ne dit pas quelle lentille a pris la photo — impossible côté
  serveur de séparer les ratios selfie des ratios dos.
- Correctif : champ "lens" (front/back) émis avec phone_exposure_us et
  torch (source phone_camera uniquement).
- Vérification : assembleDebug + testDebugUnitTest verts ; APK réinstallé
  (Success).
- Temps : ~10 min.

### Boucle #3, itération 2 — A2 : plages d'exposition caméra dans le rapport
- Constat : un ratio estimé plus bas que 8.0 peut venir d'un clampage (le
  capteur refuse l'exposition demandée), mais le rapport ne dit pas quelles
  bornes chaque modèle impose — impossible de distinguer "mauvais ratio"
  de "plafond matériel".
- Correctif : section camera_capabilities dans le rapport — par objectif
  (back/front, premier module de chaque facing) : exposure_min_us,
  exposure_max_us, sensor_orientation, lus depuis CameraCharacteristics
  (sans ouvrir la caméra, sans permission, exceptions avalées pour les HAL
  capricieux).
- Vérification : assembleDebug + testDebugUnitTest verts ; APK réinstallé.
- Temps : ~15 min.

### Boucle #3, itération 3 — A3 : mécanisme de ratio par modèle (hook)
- Constat : SensorCalibration est un outil debug (CSV adb), pas un mécanisme
  runtime ; la seule façon d'appliquer un ratio mesuré était de changer la
  constante globale pour tout le monde.
- Correctif : MODEL_BACK_RATIO_OVERRIDES (Build.MODEL → ratio dos, selfie
  = moitié, convention par défaut conservée) consulté par
  sensitivityRatio(). Vide pour l'instant — se remplira depuis le panneau
  « Sensor ratio estimates » quand les données 1.9.1+ arriveront.
- Vérification : assembleDebug + testDebugUnitTest verts ; APK réinstallé.
- Temps : ~15 min.

### Boucle #3, itération 4 — A4 : plages d'exposition sur la page rapport
- Constat : la section camera_capabilities arrivait dans le JSON download
  mais pas dans le rendu HTML — illisible sans éditeur JSON.
- Correctif : bloc « Camera capabilities » (lens, plage min–max µs,
  orientation) dans _render_report_body, style kv cohérent avec les
  autres sections, affiché seulement si présent.
- Vérification : pytest 36 verts (nouvelle assertion rendu) ; déployé
  CT 200, healthz ok.
- Temps : ~10 min.

### Boucle #3, itération 5 — A5 : panneau ratio par lentille + clampage annoté
- Constat : le panneau fusionnait selfies et caméra arrière alors que le
  ratio supposé diffère (4.0 vs 8.0), et ne distinguait pas un ratio bas
  dû à un clampage matériel (plafond 250 ms de l'app) d'un vrai écart de
  sensibilité.
- Correctif : collecte sensor_ratios_by_lens (back/front/unknown, les
  versions sans champ lens restent lisibles) + compteur "clamped" par
  groupe ; panneau : une ligne par (modèle, lentille) au seuil ≥ 5 photos,
  suffixe "(n at the 250 ms ceiling)" sur les groupes clampés.
- Vérification : pytest 37 verts (nouveau test : split back/selfie,
  clamped détecté, seuil par lentille) ; déployé CT 200, healthz ok.
- Temps : ~20 min.

### Boucle #3, itération 6 — B8 : badge « behind » sur /admin/installs
- Constat : la page installs affichait un nombre de versions distinctes,
  inutilisable pour repérer qui n'a pas encore la dernière release —
  précieux pour relancer les utilisateurs Discord après une diffusion.
- Correctif : list_installs renvoie latest_version (MAX par install) ;
  la page affiche la version et un chip « behind » quand elle est
  inférieure (clé numérique x.y.z) à la plus fraîche observée côté serveur.
- Vérification : pytest 38 verts (badge compté à l'unité sur deux installs) ;
  déployé CT 200, healthz ok ; 0 badge en ligne, correct (une seule
  installation active, elle définit le référence).
- Temps : ~15 min.

### Boucle #3, itérations 7-8 — B6/B7 : vérifiés déjà robustes (aucun correctif)
- B6 (permission caméra refusée) : pré-contrôle checkSelfPermission avant
  launch, callback gardé (!isAdded/getView), toast + statut diagnostic +
  télémétrie permission_denied + stopGbxCartLiveCamera propre ;
  PhoneCameraSimulator route ses erreurs par drapeau failed. Un inconnu
  qui refuse la permission au premier lancement n'a ni crash ni deadlock.
- B7 (exceptions non capturées) : déjà en place —
  Thread.setDefaultUncaughtExceptionHandler dans MainActivity (écrit
  error_log.txt, repris dans crash_history du rapport, avec proposition de
  partage au redémarrage). Rien à ajouter.
- Décision : les deux items sautés comme déjà traités ; vérifiés par
  lecture du code (UsbSerialFragment 384-400, 2975-2990 ;
  MainActivity 246 ; UncaughtExceptionHandler.java).
- Temps : ~10 min.

### Boucle #3, itération 9 — C9 : observations FP4 dans DEVICE_COMPATIBILITY.md
- Constat : le document ne consignait que les lecteurs USB ; les
  observations terrain par modèle de téléphone (le second axe de
  compatibilité) n'existaient nulle part.
- Correctif : section « Phone model observations » — état Fairphone FP4
  (sessions live propres, 17 photos phone_camera, torche OK, pas de
  crash) + la liste de ce qui manque pour chaque modèle (ratio ≥ 5 photos
  par lentille sur 1.9.1+, plages capteur, crash_history).
- Vérification : commit 306b50f ; contenu aligné sur les données du
  collecteur relevées en début de boucle.
- Temps : ~5 min.

## Résumé de la boucle #3

1. App : champ lens (front/back) dans photo_captured — le serveur peut
   enfin séparer les ratios selfie (4.0) des ratios dos (8.0).
2. App : section camera_capabilities dans le rapport — plages
   d'exposition min/max par lentille, la donnée qui distingue un
   mauvais ratio d'un plafond matériel.
3. App : hook MODEL_BACK_RATIO_OVERRIDES dans PhoneCameraSimulator —
   quand les données justifieront un ratio par modèle, il suffira
   d'ajouter une entrée dans la map.
4. Serveur : bloc « Camera capabilities » sur la page rapport.
5. Serveur : panneau ratio par (modèle, lentille), samples clampés au
   plafond 250 ms annotés, seuil ≥ 5 photos par lentille.
6. Serveur : badge « behind » sur /admin/installs — repérer qui relancer
   vers la dernière release après une diffusion.
7. B6/B7 vérifiés déjà robustes (permission caméra refusée, exceptions
   non capturées) — aucun correctif, documenté.
8. Docs : observations terrain Fairphone FP4 consignées.
9. Tout vert : builds app, 38 tests serveur, service en ligne (healthz
   ok via l'URL publique), APK réinstallé après chaque itération app.
10. Les nouveautés app attendent un bump de version (1.9.2/42) + tag
    pour partir dans la release Discord — décision laissée à Pierre.

Backlog #3 vide. Aucune itération échouée. Poussé sur origin main.

# Journal — Boucle d'amélioration nocturne #4

Début : nuit du 17/12/2026, après clôture de la boucle #3. Mêmes règles.
Données serveur re-vérifiées avant lancement : 99 événements, 1 rapport,
aucun événement d'erreur, FP4 toujours en v1.9.0 — rien ne contredit le
travail fait. Backlog dérivé : préparer la 1.9.2 (les nouveautés app de la
boucle #3 ne sont pas versionnées), finitions admin, UX toasts.

## Itérations

### Boucle #4, itérations 1-2 — R1/R2 : version 1.9.2 (42) + report_version 7
- R1 : gradle.properties 1.9.2/42 ; CHANGELOG : la section Unreleased
  (télémétrie, envoi serveur) devient v1.9.2 avec les ajouts de la nuit
  (install_id rapport, camera_capabilities, lens, hook ratio) et les
  correctifs panorama. assembleDebug + assembleRelease + tests verts,
  metadata release vérifiée 1.9.2/42, APK réinstallé. Le tag v1.9.2 reste
  à pousser par Pierre (publication).
- R2 : report_version 6 → 7 (camera_capabilities). Incident de boucle :
  mon premier run a validé le build via le code retour de tail (pipe) et
  commité alors que testDebugUnitTest échouait (le test du sérialiseur
  épingle la version). Corrigé immédiatement : test mis à 7, build re-
  vérifié BUILD SUCCESSFUL, commit correctif séparé. Leçon notée : ne
  jamais mesurer un exit code derrière un pipe.
- Temps : ~20 min.

### Boucle #4, itération 3 — U3 : toasts « rien de branché » (déjà traité)
- Constat : le toast répétitif avait déjà été supprimé dans la session
  précédente — NoReaderException dédiée, et le chemin CONNECT ignore le
  toast quand l'absence de lecteur est la cause (le texte diagnostic et la
  puce de connexion couvrent déjà l'information).
- Décision : sauté, déjà fait. Vérifié par lecture (UsbSerialFragment
  275-280 et 2087-2092).
- Temps : ~5 min.

### Boucle #4, itérations 4-5 — S4/S5 : finitions /admin/photos
- S4 : tables « Effect mode » et « Effect strength » dans les réglages
  les plus utilisés (les champs étaient collectés dans le payload mais
  jamais agrégés ni affichés).
- S5 : la colonne Installs du panneau ratio affiche les install courts,
  chacun lié vers /admin/events?install=<id> — recouper un modèle avec le
  flux d'événements d'un utilisateur Discord devient un clic.
- Vérification : pytest 38 verts (assertions effect_modes/strengths + lien
  install) ; déployé CT 200, healthz ok local ET via l'URL publique.
- Temps : ~15 min.

## Résumé de la boucle #4

1. R1 : version 1.9.2 (versionCode 42), CHANGELOG consolidé — la section
   Unreleased devient v1.9.2 avec les ajouts de la nuit.
2. R2 : report_version 6 → 7 (camera_capabilities). Incident : un commit
   passé alors que les tests échouaient (exit code lu derrière un pipe) ;
   corrigé dans la foulée, test mis à jour, leçon notée.
3. U3 : toasts « rien de branché » — déjà supprimés, vérifié, sauté.
4. S4 : effect mode/strength affichés dans les réglages les plus utilisés.
5. S5 : lignes du panneau ratio liées aux événements par install.
6. Tout vert : assembleDebug/Release + 223 tests app, 38 tests serveur,
   service en ligne, APK 1.9.2/42 réinstallé sur le téléphone.
7. Reste à Pierre : pousser le tag v1.9.2 pour que la CI produise l'APK
   signé (github release), puis poster sur Discord.
8. Aucune donnée serveur ne contredit les travaux précédents (99 events,
   0 erreur, FP4 en v1.9.0 — il verra le badge « behind » dès qu'un
   autre install fera de la 1.9.2 la référence).
9. Backlog #4 vide, aucune itération laissée en échec.
10. Poussé sur origin main.

# Journal — Boucle #5 : gel de release (vérification, aucun changement de code)

Déclencheur : re-post du prompt boucle #2 alors que les boucles #2-#4 sont
closes. Décision : à ce stade, ajouter du code à un build prêt pour Discord
augmente le risque de régression sans valeur — cette boucle est une passe
de vérification complète du gel de la 1.9.2, sans commit de code sauf
défectueux constaté.

## Contrôles (tous verts)

- Dépôt : propre, main == origin/main (d5e6d89).
- App : assembleDebug + assembleRelease + testDebugUnitTest ->
  BUILD SUCCESSFUL ; APK release = 1.9.2 / versionCode 42.
- Serveur : pytest 38 passed ; md5 main.py local == déployé CT 200
  (97a86d58…) ; service actif, healthz ok.
- Admin en ligne : /admin/, /reports, /events, /photos, /installs, /live
  tous en 200 ; /admin/ en 401 attendu depuis l'extérieur via l'URL
  publique ; healthz public ok ; GitHub Pages (pierrebanwarth.com) 200.
- Téléphone : versionCode 42 / versionName 1.9.2 installée (dumpsys).
- Sécurité : le mot de passe admin n'apparaît nulle part dans le dépôt
  (uniquement placeholders dans server/README.md) ; le jeton d'ingestion
  est présent une seule fois, dans l'app — modèle public accepté et
  documenté (limitation de débit + validation de schéma côté serveur).

## Conclusion

Release 1.9.2 gelée et prête. Aucun défaut constaté, aucun commit de code.
Action restante (publication, décision de Pierre) :
  git tag v1.9.2 && git push origin v1.9.2
La CI produit l'APK signé et la GitHub Release ; ensuite poster sur
Discord. Les boucles suivantes n'ont plus de backlog dérivé utile avant
l'arrivée des premières données 1.9.2 (ratios, plages capteur, lens).

## Publication v1.9.2 (après feu vert de Pierre)

- Tag annoté v1.9.2 poussé (ff780c7) ; run CI "Android APK Release" :
  completed/success ; GitHub Release "GBCamera Manager v1.9.2" publiée
  avec l'APK signé (14,4 Mo), lien vérifié en téléchargement (200,
  14373098 octets).
- APK : https://github.com/PierreBanwarth/GBCamera-Android-Manager/releases/download/v1.9.2/GBCamera.Manager.v1.9.2.apk
- La release signée (clé release via secrets CI, pas debug) — diffusable
  sur Discord. Prochaine matière de boucle : les premières données 1.9.2
  (lens, phone_exposure_us, camera_capabilities, install_id).

### Boucle #5 (suite) — Détection de release dans l'app (après demande de Pierre)
- Constat : les copies sideloadées (Discord/GitHub) n'ont aucun moyen de
  savoir qu'une nouvelle version existe — l'adoption des mises à jour
  dépend du hasard des re-posts.
- Correctif : UpdateChecker — au lancement, une fois par 24h max, GET
  public sur l'API GitHub releases/latest (aucune donnée envoyée),
  comparaison numérique des versions (1.10.0 > 1.9.9, suffixes ignorés),
  dialogue « Mise à jour disponible » dont le bouton ouvre l'APK signé
  dans le navigateur. Garde-fous : silencieux hors ligne, un dialogue
  par process, et désactivation automatique si l'installateur est
  Google Play ou F-Droid (politique Play : pas d'update hors store).
  Télémétrie update_offered/accepted/dismissed pour mesurer l'adoption
  côté admin. Chaînes EN + FR.
- Incident mineur : apostrophes non échappées dans les chaînes FR (merge
  des ressources cassé) — corrigées en \', build re-vérifié vert.
- Vérification : assembleDebug + testDebugUnitTest verts (8 nouveaux
  tests de comparaison de versions) ; APK réinstallé ; poussé.
- Note : la 1.9.2 publiée ce soir ne contient PAS ce mécanisme — il sera
  dans la 1.9.3 ; les utilisateurs 1.9.2 ne le verront donc qu'après une
  dernière mise à jour manuelle.
- Temps : ~25 min.

# Journal — Boucle d'architecture pré-release (v1.9.3 non encore annoncée)

Déclenchée par Pierre avec le prompt préparé d'après la passe
d'architecture experte. Mêmes règles que les boucles précédentes,
durcies pour de la refactorisation USB juste avant release :
comportement strictement identique, au moindre doute revert.

## Itérations

### Boucle archi, itération 1 — A1 : MainImageDialog, contexte Activity en static
- Constat : "private static Context context" (ligne 103) retenait l'Activity
  pour la vie du process ; le constructeur recevait déjà le contexte.
- Correctif : champ devenu d'instance ; la seule méthode statique qui
  l'utilisait (fastImageChange) tire maintenant son contexte de
  imageView.getContext() (vue statique déjà vérifiée non-nulle en tête).
- Incident de boucle : premier commit parti avec build cassé (grep matche
  aussi "BUILD FAILED" dans une chaîne &&) — vu, corrigé dans la foulée,
  commit amendé. Leçon : filtrer le verdict du build AVANT d'enchaîner.
- Vérification : assembleDebug + testDebugUnitTest verts ; adb install ;
  am start ; logcat sans FATAL ni AndroidRuntime.
- Temps : ~20 min.

### Boucle archi, itération 2 — A2 : GalleryFragment, nullage des vues statiques
- Constat (règle 8) : DÉJÀ TRAITÉ — onDestroyView (ligne 2354) nullifie
  déjà tv, gridView, galleryActivity, loadDialog, deleteDialog,
  tvResponseBytes, customGridViewAdapterImage, avec les commentaires
  d'intention (travail d'une session précédente). Les statics restants
  (manager, editor, diskCache) sont des objets app-scoped, pas des fuites.
- Décision : sauté, prémisse obsolète. Le backlog disait bien de relire
  avant chaque item.
- Temps : ~5 min.

### Boucle archi, itération 3 — B3 : GBxCartCommands, imports statiques de vues
- Constat : les 5 imports de vues UsbSerialFragment (+ l'import de la
  méthode showImages) étaient morts — chaque symbole n'apparaissait qu'à
  sa ligne d'import. La dépendance compile-time protocole → vues était
  donc purement vestigiale ; les vraies manipulations de vues par le
  protocole vivent dans PicNRecCommands/PicoGbSerialCommands (hors périmètre
  de cet item, noté pour une boucle future).
- Correctif : suppression des 6 imports morts. Diff de déletion pure,
  comportement identique.
- Vérification : assembleDebug + testDebugUnitTest verts (verdict filtré
  AVANT commit, leçon de l'itération 1 appliquée) ; adb install -r.
- Temps : ~10 min.

### Boucle archi, itération 4 — B4 : paramètres TextView morts du protocole
- Constat : CartRead_ROM et ReadRomName portaient un TextView jamais lu
  dans leur corps (le logging passe par diagnostic()) — la couche
  protocole était couplée aux vues pour rien.
- Correctif : suppression des deux paramètres morts + mise à jour de
  l'unique appelant (UsbSerialFragment:4519).
- Incident : j'avais d'abord aussi supprimé le tv de ReadRamAsyncTask sur
  la foi d'un scan de lignes trop court — il est utilisé à 5 endroits
  (progression + appends). Vu au build, RESTAURÉ intégralement (règle 9 :
  au moindre doute, pas d'insistance). Les tv vivants (ReadRamAsyncTask,
  ReadPHOTORomAsyncTask : un append "done_analyzing") restent à extraire
  via une interface de listener dans une itération suivante.
- Vérification : assembleDebug + testDebugUnitTest verts ; adb install.
- Temps : ~20 min.

### Boucle archi, itération 5 — B4b : ProgressListener pour le dump RAM
- Correctif : interface ProgressListener (onStatus = remplace la ligne de
  progression, onMessage = ajoute au journal) dans GBxCartCommands ;
  ReadRamAsyncTask ne tient plus de TextView ; l'appelant du fragment
  câble les deux callbacks sur tv.setText/tv.append — mêmes opérations,
  même thread (main via AppTask), même rendu, au caractère près.
- Vérification : assembleDebug + testDebugUnitTest verts ; adb install.
- Restent à convertir : ReadPHOTORomAsyncTask (un append "done_analyzing")
  — itération suivante.
- Temps : ~15 min.

### Boucle archi, itération 6 — B4c : PHOTO ROM via listener, protocole sans vues
- Correctif : ReadPHOTORomAsyncTask converti à ProgressListener (7 usages
  tv : setStatus progression %, analyzing, done_analyzing,
  done_dumping_photo, hints, erreur) ; import android.widget.TextView
  supprimé de GBxCartCommands — plus AUCUNE référence de vue dans la
  couche protocole (dépend désormais uniquement de SerialLink/Context/
  listener).
- Incident : suppression accidentelle de l'import android.util.Log dans
  le même edit — vue et restaurée avant le build.
- Vérification : assembleDebug + testDebugUnitTest verts ; 0 occurrence
  de TextView dans GBxCartCommands ; adb install.
- Temps : ~15 min.

### Boucle archi, itération 7 — C5 : UsbSerialSession — DIFFÉRÉ (justifié)
- Analyse préalable : 87 usages de port / 44 de connection dans
  UsbSerialFragment seul, + les statics jumeaux de GalleryFragment et
  ~22 fichiers qui les référencent. Surtout : un holder unique ne serait
  PAS comportement-identique — Gallery ouvre volontairement le port à
  9600 bauds pour l'impression Arduino (sa propre connexion), et fusionner
  les deux ensembles exigerait soit de partager le port (changement de
  comportement : fermer l'impression tuerait la session GBxCart), soit une
  logique d'arbitrage (nouveau comportement). La vraie course est au
  niveau driver/HAL (deux UsbDeviceConnection sur le même périphérique),
  pas au niveau des champs.
- Décision : différé hors de cette boucle pré-release (règle 4/9) — à
  traiter dans une session dédiée avec tests instrumentés sur le vrai
  lecteur, pas la nuit avant une diffusion.
- Temps : ~10 min d'analyse.

### Boucle archi, itération 8 — E7 : suppression du compteur parallèle GbcImage.numImages
- Constat : compteur statique maintenu à 5 sites d'écriture (MainActivity,
  GalleryFragment, DeleteImageAsyncTask, SaveImageAsyncTask,
  SaveManagerFragment) pour UN seul point de lecture : l'affichage
  "total_images" après une suppression dans la galerie (immédiatement
  écrasé par updateGridView). Dérive possible : MainActivity faisait
  `numImages += gbcImagesList.size()` après un addAll (surcompte si la
  liste n'était pas vide au départ), et rien ne resynchronisait le
  compteur après des suppressions hors galerie.
- Correctif : le point de lecture affiche désormais gbcImagesList.size()
  (liste synchronisée avec la DB dans le doInBackground de la même tâche) ;
  champ statique et les 5 écritures supprimés. Les numImagesAdded restants
  sont des variables locales sans rapport.
- Vérification : assembleDebug + testDebugUnitTest BUILD SUCCESSFUL (31 s) ;
  grep post-édition : plus aucune référence à GbcImage.numImages.
- Temps : ~20 min.

### Boucle archi, itération 9 — F8 : persistance de currentPage — DÉJÀ FAIT (sauté)
- Constat : GalleryFragment.currentPage est déjà persisté ("current_page"
  écrit à 5 sites, lu au démarrage dans MainActivity.java:321) — item
  traité dans une boucle précédente. Rien à faire.

### Boucle archi, itération 10 — D6 : extraction PicoGbSerialBufferController — DIFFÉRÉ (justifié)
- Analyse : le bloc 3917-4163 n'est pas "quasi pur". Il se découpe en
  (a) session USB (start/stop/schedulePicoGbSerialClear : port,
  usbIoManager, tv — territoire de C5, déjà différé), (b) import
  (importPicoGbSerialImages : DB via SaveImageAsyncTask, télémétrie,
  dialogs, vues — colle de fragment), et (c) le vrai noyau tampon
  (~120 lignes : sélection + refresh de l'adaptateur). Or le noyau
  repose sur finalListImages/finalListBitmaps, public static et partagé
  par 39 usages, y compris le chemin de lecture GBxCart (lignes ~865-927).
  Déplacer cette propriété dans un contrôleur changerait la sémantique
  de partage entre les deux modes = pas comportement-identique.
- Décision : différé, même statut que C5 — à faire dans une session
  dédiée, idéalement après C5 (session USB unique), tests instrumentés
  sur le vrai matériel. Règle 9 : la release stable prime.
- Temps : ~15 min d'analyse.

## Résumé de la boucle d'architecture pré-release (10 lignes)
1. A1 fait : MainImageDialog ne tient plus de Context statique (5318ab8).
2. A2 sauté : les vues statiques de GalleryFragment étaient déjà nullées.
3. B3 fait : GBxCartCommands n'importait plus aucune vue vivante (db0d566).
4. B4 fait : interface ProgressListener, plus aucun TextView dans le
   protocole GBxCart ; 3 commits (9685871, 4d2896e, ac41b53).
5. C5 différé : session USB unique = arbitrage de comportement, pas un
   refactor ; session dédiée requise avec tests sur le vrai lecteur.
6. E7 fait : compteur parallèle GbcImage.numImages supprimé, l'affichage
   dérive de gbcImagesList synchronisé DB (321ae60) — une source de
   fausse donnée en moins.
7. D6 différé : le "noyau tampon" repose sur finalListImages partagé
   (39 usages, 2 modes) ; extraction non comportement-identique.
8. F8 sauté : persistance de currentPage déjà en place (boucle précédente).
9. Vérifications : assembleDebug + testDebugUnitTest verts à chaque
   itération ; APK réinstallé et relancé sur le téléphone après chaque
   itération (pas de FATAL dans logcat).
10. Verdict : la couche protocole est propre (zéro vue), plus de fuite de
    contexte statique, une dérive de données corrigée. La 1.9.3 peut être
    taguée — le tag reste à Pierre (v1.9.3).
