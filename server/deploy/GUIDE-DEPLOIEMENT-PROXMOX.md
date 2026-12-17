# Guide de déploiement — Collecteur GBCamera sur ton Proxmox

**Date cible : 17 décembre 2026 — durée estimée : ~1 h à 1 h 15**
(30 min si tout se passe bien, le reste c'est de la marge de propagation DNS)

Ce guide est à suivre dans l'ordre. Chaque étape a une commande, le résultat
attendu, et un point de contrôle avant de continuer. Les blocs "à remplir"
sont à noter dans ton gestionnaire de mots de passe au fur et à mesure.

Ce que tu dois avoir sous la main :

- un compte Cloudflare (gratuit, crée-le sur https://dash.cloudflare.com/sign-up si besoin) ;
- tes identifiants OVH (accès au domaine pierrebanwarth.com) ;
- un accès SSH/console à l'hôte Proxmox ;
- ton téléphone avec l'app installée ;
- ce dépôt Git à jour (voir étape 0).

---

## Étape 0 — Préparer le terrain (5 min)

Le conteneur LXC ira chercher le code sur GitHub : le dépôt doit être à
jour avant de commencer.

```bash
cd "/c/Users/Pierre/Pictures/GB Camera/dev/android dev/GBCamera-Android-Manager"
git status            # doit être propre (rien d'attendu)
git log --oneline -1  # doit afficher ton dernier commit
git push origin main  # si le git status affiche "up to date", c'est bon
```

**Contrôle** : sur https://github.com/PierreBanwarth/GBCamera-Android-Manager,
le dernier commit visible doit être celui qui contient ce guide.

---

## Étape 1 — Générer les secrets (5 min)

Sur ton PC (Python est déjà utilisé par le dépôt) :

```bash
python -c "import secrets; print('JETON:', secrets.token_urlsafe(32))"
python -c "import secrets; print('MOT DE PASSE ADMIN:', secrets.token_urlsafe(18))"
```

Note les deux valeurs dans ton gestionnaire de mots de passe :

- [ ] JETON (serveur + app) : `______________________________`
- [ ] MOT DE PASSE ADMIN (page /admin/) : `______________________________`

---

## Étape 2 — Cloudflare : créer la zone (10 min)

Objectif : que Cloudflare gère le DNS de pierrebanwarth.com, sans toucher
à GitHub Pages.

1. Connecte-toi sur https://dash.cloudflare.com.
2. **Add a domain** → `pierrebanwarth.com` → plan **Free**.
3. Cloudflare t'affiche **deux serveurs de noms** (du style
   `xxx.ns.cloudflare.com` et `yyy.ns.cloudflare.com`). Note-les :

   - [ ] NS 1 : `______________________________`
   - [ ] NS 2 : `______________________________`

4. **Avant de continuer**, crée les enregistrements DNS dans la zone
   Cloudflare (bouton *Add record*). Ce sont tes enregistrements actuels,
   relevés le 16/12/2026 — recopie-les à l'identique :

   | Type | Nom | Contenu | Proxy |
   |---|---|---|---|
   | A | `@` | `185.199.108.153` | DNS only (nuage gris) |
   | A | `@` | `185.199.109.153` | DNS only (nuage gris) |
   | A | `@` | `185.199.110.153` | DNS only (nuage gris) |
   | A | `@` | `185.199.111.153` | DNS only (nuage gris) |
   | CNAME | `www` | `pierrebanwarth.github.io` | DNS only (nuage gris) |
   | TXT | `@` | `google-site-verification=dQVpG6ZqR5UV86QCGZyXZeaCx0e5BRCrvm-VR1OnulQ` | — |
   | TXT | `_github-pages-challenge-pierrebanwarth` | `9951c1c7cd9e1caf64d6a1ffbe2c8b` | — |

   Les quatre enregistrements A peuvent porter le même nom `@` : c'est
   normal, les adresses 185.199.x.x sont celles de GitHub Pages. Le nuage
   doit être **gris** (DNS only) pour ces cinq entrées : on ne change rien
   au fonctionnement actuel du site. Le TXT `_github-pages-challenge-...`
   est la vérification de domaine GitHub Pages : sans lui, GitHub peut
   re-demander la vérification du domaine après la bascule.

**Contrôle** : la zone Cloudflare affiche 7 enregistrements et te dit
« Change your nameservers ».

---

## Étape 3 — OVH : basculer les serveurs DNS (5 min + propagation)

1. Connecte-toi sur https://www.ovh.com/manager → **Noms de domaine** →
   `pierrebanwarth.com` → onglet **Serveurs DNS** (ou "Serveurs de noms").
2. Remplace `dns103.ovh.net` et `ns103.ovh.net` par les deux Cloudflare
   notés à l'étape 2. OVH demande une confirmation (et parfois un code par
   e-mail).

Pendant la propagation, GitHub Pages continue de répondre : l'ancienne zone
OVH reste active tant que les résolveurs ne basculent pas, et elle contient
déjà les bonnes valeurs.

**Contrôle** (à faire 15-30 min plus tard, depuis ton PC) :

```bash
nslookup -type=NS pierrebanwarth.com
```

Attendu : les deux serveurs de noms Cloudflare apparaissent. Tant que les
OVH apparaissent encore, la propagation continue — tu peux déjà faire les
étapes 4 et 5 en parallèle, elles n'utilisent pas le domaine.

**Dépannage** : si https://pierrebanwarth.com ne répond plus après la
propagation, vérifie dans Cloudflare que les 7 enregistrements existent
exactement comme dans le tableau ci-dessus (le plus souvent : un A
manquant, ou un nuage orange activé par erreur). Rien n'est perdu : la
configuration OVH précédente reste dans ton compte OVH si tu dois revenir
en arrière (il suffit de remettre dns103/ns103).

---

## Étape 4 — Créer le conteneur LXC (10 min)

Sur l'hôte Proxmox (SSH ou console) :

```bash
# Lister les templates Debian disponibles et en choisir un
pveam update
pveam available | grep debian-12

# Télécharger le template (adapte la version exacte affichée ci-dessus)
pveam download local debian-12-standard_12.7-1_amd64.tar.zst

# Créer le conteneur — vérifie que l'ID 200 est libre (pct list),
# sinon choisis un autre numéro et garde-le pour la suite
pct create 200 local:vztmpl/debian-12-standard_12.7-1_amd64.tar.zst \
  --hostname gbcam-collector --memory 512 --swap 512 --cores 1 \
  --rootfs local-lvm:4 --net0 name=eth0,bridge=vmbr0,ip=dhcp \
  --unprivileged 1 --onboot 1 --start 1

pct enter 200
```

Points importants :

- `--onboot 1` : le conteneur redémarre seul après une coupure de courant.
- Le nom `gbcam-collector` apparaîtra dans la liste des CT de Proxmox.
- `pct enter` te place **à l'intérieur** du conteneur : les commandes des
  étapes suivantes s'exécutent là.

**Contrôle** : `ping -c 2 deb.debian.org` depuis l'intérieur du conteneur
répond (le conteneur a accès à Internet).

---

## Étape 5 — Installer le collecteur (10 min)

Toujours **dans le conteneur** (`pct enter 200`) :

```bash
apt update && apt install -y python3-venv git

# Utilisateur dédié, sans mot de passe, sans shell de login
adduser --system --group --home /opt/gbcamera-collector collector

# Récupérer le code (le dépôt doit être à jour — étape 0)
git clone https://github.com/PierreBanwarth/GBCamera-Android-Manager.git /tmp/gbcam
mkdir -p /opt/gbcamera-collector/server
cp -r /tmp/gbcam/server/app /tmp/gbcam/server/requirements.txt /tmp/gbcam/server/deploy /opt/gbcamera-collector/server/

# Environnement Python isolé
python3 -m venv /opt/gbcamera-collector/venv
/opt/gbcamera-collector/venv/bin/pip install -r /opt/gbcamera-collector/server/requirements.txt

# Dossier de données (SQLite + rapports)
mkdir -p /var/lib/gbcamera-collector
chown collector: /var/lib/gbcamera-collector
```

Créer le fichier de configuration `/etc/gbcamera-collector.env` :

```bash
cat > /etc/gbcamera-collector.env <<'EOF'
GBCAM_INGEST_TOKEN=COLLE_LE_JETON_DE_ETAPE_1
GBCAM_ADMIN_PASSWORD=COLLE_LE_MOT_DE_PASSE_DE_ETAPE_1
GBCAM_DATA_DIR=/var/lib/gbcamera-collector
EOF
chown root:collector /etc/gbcamera-collector.env
chmod 640 /etc/gbcamera-collector.env
```

Installer et démarrer le service :

```bash
cp /tmp/gbcam/server/deploy/gbcamera-collector.service /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now gbcamera-collector

# Test local :
curl -s http://127.0.0.1:8000/healthz
```

**Contrôle** : la dernière commande répond `{"status":"ok"}`.

**Dépannage** :
```bash
systemctl status gbcamera-collector    # état du service
journalctl -u gbcamera-collector -n 30 # derniers messages d'erreur
```
Cause fréquente : une faute de frappe dans `/etc/gbcamera-collector.env`
(le service refuse de démarrer si `GBCAM_INGEST_TOKEN` est absent ou vide).

---

## Étape 6 — Le tunnel Cloudflare (15 min)

Toujours **dans le conteneur**. Objectif : exposer le collecteur en HTTPS
sans ouvrir de port sur la Freebox.

```bash
# Dépôt officiel cloudflared (Debian)
mkdir -p --mode=0755 /usr/share/keyrings
curl -fsSL https://pkg.cloudflare.com/cloudflare-main.gpg | tee /usr/share/keyrings/cloudflare-main.gpg >/dev/null
echo 'deb [signed-by=/usr/share/keyrings/cloudflare-main.gpg] https://pkg.cloudflare.com/cloudflared any main' | tee /etc/apt/sources.list.d/cloudflared.list
apt update && apt install -y cloudflared

# Connexion à ton compte (le conteneur n'a pas de navigateur :
# la commande affiche une URL https://dash.cloudflare.com/argotunnel/... —
# copie-la dans le navigateur de ton PC, connecte-toi, choisis
# pierrebanwarth.com)
cloudflared tunnel login

# Créer le tunnel — NOTE L'IDENTIFIANT affiché (format UUID) :
cloudflared tunnel create gbcamera-collector
```

- [ ] IDENTIFIANT DU TUNNEL (UUID) : `______________________________`

Créer la route DNS (le sous-domaine gbcam apparaît alors dans Cloudflare,
nuage orange) :

```bash
cloudflared tunnel route dns gbcamera-collector gbcam.pierrebanwarth.com
```

Créer la configuration (remplace les deux `<TUNNEL-ID>` par l'UUID noté) :

```bash
mkdir -p /etc/cloudflared
cat > /etc/cloudflared/config.yml <<'EOF'
tunnel: <TUNNEL-ID>
credentials-file: /etc/cloudflared/<TUNNEL-ID>.json
ingress:
  - hostname: gbcam.pierrebanwarth.com
    service: http://127.0.0.1:8000
  - service: http_status:404
EOF
cp /root/.cloudflared/<TUNNEL-ID>.json /etc/cloudflared/
chmod 600 /etc/cloudflared/config.yml /etc/cloudflared/<TUNNEL-ID>.json
```

Démarrer le tunnel en service permanent :

```bash
cloudflared service install
systemctl enable --now cloudflared
systemctl status cloudflared     # doit être "active (running)"

# Test depuis l'extérieur (ton PC ou ton téléphone en 4G, pas en Wi-Fi local) :
curl -s https://gbcam.pierrebanwarth.com/healthz
```

**Contrôle** : `{"status":"ok"}` depuis l'extérieur de la maison.

**Dépannage** :
- `status 530` ou `1033` dans le navigateur → le tunnel est coupé :
  `systemctl status cloudflared` et `journalctl -u cloudflared -n 30` ;
  cause fréquente : l'UUID mal recopié dans `config.yml`.
- La page admin `https://gbcam.pierrebanwarth.com/admin/` doit demander un
  identifiant : `admin` + le mot de passe de l'étape 1.

À partir d'ici, le serveur est **en ligne et fonctionnel**. Vérifie dans
l'admin (`/admin/` → Dashboard) : « Reports: 0, Events: 0 » — c'est normal.

---

## Étape 7 — Brancher l'app (15 min)

Sur ton PC, dans le dépôt :

1. Ouvre
   `app/src/main/java/com/mraulio/gbcameramanager/diagnostics/DiagnosticReportUpload.java`
   et remplace les deux placeholders :

   - `SERVER_BASE_URL` → `"https://gbcam.pierrebanwarth.com"`
   - `INGEST_TOKEN` → le jeton de l'étape 1

2. Compile et installe sur ton téléphone (mise à jour, conserve les données) :

   ```powershell
   .\scripts\update-phone.ps1
   ```

3. **Test rapport** : dans l'app → menu → *Rapport de debug* → vérifier le
   contenu → bouton **Envoyer au serveur**. Message attendu : « Le rapport a
   été transmis au serveur de diagnostic. »

4. **Test télémétrie** : Réglages → *Statistiques anonymes* → active la case.
   Prends une photo en mode caméra téléphone dans la vue live, puis attends
   d'être en Wi-Fi (l'envoi part dès que possible) et rafraîchis la page
   d'events dans l'admin : l'événement `photo_captured` doit apparaître.

5. Committe la configuration réelle :

   ```bash
   git add -A && git commit -m "feat(diagnostics): point the app at the deployed collector"
   git push origin main
   ```

**Note sur le jeton** : il sera visible dans le dépôt public et extractible
de l'APK — c'est le modèle accepté dès le départ ; le serveur encaisse
grâce à la limite de débit (60 requêtes/h/IP), les plafonds de taille et
la validation du schéma. Ne mets jamais `GBCAM_ADMIN_PASSWORD` dans le
dépôt, lui doit rester uniquement dans le conteneur.

**Contrôle final** :
- [ ] `curl -s https://gbcam.pierrebanwarth.com/healthz` → `{"status":"ok"}`
- [ ] page `/admin/` accessible avec admin + mot de passe
- [ ] rapport envoyé depuis le téléphone visible dans /admin/reports
- [ ] événement `photo_captured` visible dans /admin/events
- [ ] https://pierrebanwarth.com (GitHub Pages) fonctionne toujours
- [ ] le conteneur démarre bien (redémarre-le : `pct reboot 200`, puis
      re-teste healthz)

---

## Le jour après — vérifications de routine

- Sauvegarde : le conteneur est couvert par les vzdump Proxmox habituels ;
  vérifie qu'il est bien inclus dans le planning de sauvegarde.
- Récupération des données : dans /admin/ → « Export events (JSON) » et
  « Export database (SQLite) », ou directement
  `/var/lib/gbcamera-collector/` dans le conteneur.
- Mise à jour du serveur plus tard : dans le conteneur, lance
  ```bash
  /opt/gbcamera-collector/server/deploy/update-collector.sh
  ```
  (git pull + sauvegarde de rollback dans `server.bak` + copie du code +
  redémarrage + contrôle /healthz ; en cas d'échec, restaurer
  `server.bak/app` et redémarrer)
- En cas de coupure longue de la connexion maison : rien à faire, les apps
  mettent les événements en file d'attente et WorkManager les envoie quand
  le serveur répond à nouveau.

## En cas d'abandon / retour arrière

- **DNS** : chez OVH, remets `dns103.ovh.net` / `ns103.ovh.net` — la zone
  OVH est intacte, tout revient comme avant en quelques heures.
- **Conteneur** : `pct stop 200 && pct destroy 200` — aucun service externe
  n'en dépend.
- **App** : sans serveur, le bouton « Envoyer au serveur » affiche une
  erreur réseau propre ; l'email et tout le reste de l'app fonctionnent.
