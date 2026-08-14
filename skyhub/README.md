# SkyHub

Serveur API REST central (Java 21, Spring Boot 3.3) reliant tous les éléments :

```
Star Selector ──────────► SkyHub :8080 ─────► Pilote de monture :8081
(carte du ciel)        │ relais            (NexStar / iOptron / LX200 / SynScan Pilot)
                       │
ASI Capture ──────────►│ stockage previews (~/.skyhub/previews)
(caméra ZWO)           │
                       ▼
              page web http://localhost:8080
```

## Build & lancement

```bash
mvn package
java -jar target/skyhub-1.0.jar
```

Lancer le pilote de monture avec **port API 8081** (champ dans sa barre d'outils), Star Selector et ASI Capture pointent sur `http://localhost:8080/api` (défaut).

Configuration dans `application.properties` (ou `--mount.url=...` en ligne de commande) :

```properties
server.port=8080
mount.url=http://localhost:8081/api
hub.storage=${user.home}/.skyhub
```

## API JSON

### Télescope (relais vers le pilote, contrat Star Selector inchangé)

- `GET /api/position` → `{"ra":250.42,"dec":36.46,"tracking":true,"aligned":true,"name":"CEM40"}`
- `POST /api/goto` ← `{"ra":deg,"dec":deg,"name":"M13"}`
- `POST /api/sync` ← même format (« tu n'es pas là, tu es là »)
- Les codes d'erreur du pilote (409 non alignée…) sont transmis tels quels ; 503 si le pilote est injoignable.

### Previews caméra

- `POST /api/preview` ← format envoyé par ASI Capture :
  ```json
  {"name":"...","camera":"ZWO ASI2600MC Pro","camera_id":"ZWO ASI2600MC Pro#0","role":"imagerie","date":"...","exposure_us":30000000,"gain":100,"offset":30,"width":3120,"height":2088,"format":"jpeg","data":"<base64>"}
  ```
  `camera_id` distingue deux caméras de même modèle (jusqu'à 6) ; `role` vaut `imagerie` ou `guidage`. Les deux sont optionnels : sans eux, le serveur prend le nom comme id et déduit le rôle d'après le modèle.
- `GET /api/previews?limit=50` → liste des métadonnées, plus récent d'abord.
- `GET /api/cameras?limit=6` → dernier preview de **chaque caméra** (jusqu'à 6), imagerie d'abord. Base du panneau multi-caméras du tableau de bord.
- `GET /api/previews/{name}` → métadonnées d'un preview (`{name}` avec ou sans `.fits`).
- `GET /api/previews/{name}/image` → le JPEG.
- `DELETE /api/previews/{name}`

### Hub

- `GET /api/status` → `{"mount_url":"...","mount_ok":true,"previews":12}`
- `GET /api/config` / `PUT /api/config` ← `{"mount_url":"http://192.168.1.50:8081/api"}` — changement de pilote à chaud.
- `GET /api/target` → dernière cible désignée (mémorisée à chaque goto/sync) : `{"name":"M13","ra":250.42,"dec":36.46,"action":"goto","since":"..."}` ou `{"target":null}`.
- `GET /api/weather?lat=&lon=` → météo horaire du jour (proxy Open-Meteo, sans clé). Sans paramètres, utilise `site.lat`/`site.lon` de la configuration.

## Pages web

- `http://localhost:8080` : vue position + galerie des previews.
- `http://localhost:8080/dashboard.html` : **tableau de bord** en 4 panneaux — infos télescope, caméras connectées (imagerie / guidage détecté d'après le nom, avec preview), cible en cours et écart au pointage, et météo dans 1 h au lieu d'observation. Chaque panneau s'actualise tout seul (position 2 s, météo 10 min).

Lieu météo : par défaut Paris, modifiable dans `application.properties` (`site.lat` / `site.lon`) ou via `?lat=&lon=`.

## Sites Frogans (FSDL 4.0)

SkyHub génère **cinq sites Frogans locaux distincts**, chacun avec son `home.fsdl`, régénérés automatiquement **toutes les 5 secondes** et servis aussi par HTTP. Les slides s'auto-rafraîchissent côté Frogans Player (`expire='yes' delay='5'` + `<next file='/home.fsdl'/>`).

- **menu** — page d'accueil, boutons qui redirigent vers les quatre autres sites (`address='test*camera'`, etc.)
- **telescope** — infos monture
- **camera** — une seule caméra (la première, ou celle choisie dans le dashboard)
- **cible** — cible en cours
- **meteo** — météo dans 1 h

URLs HTTP correspondantes : `/fsdl/menu.fsdl` (ou `/fsdl/`), `/fsdl/telescope.fsdl`, `/fsdl/camera.fsdl`, `/fsdl/cible.fsdl`, `/fsdl/meteo.fsdl`. Images : `/fsdl/img/{fichier}`, fond : `/fsdl/bk.png`.

### Dossiers sur disque

Chaque site est écrit dans son propre dossier `network-….site-…` :

```properties
fsdl.root=~/.FrogansPlayer/developers/test/frogans-sites
fsdl.dir.menu=network-0038002t00370038.site-0037002x0038002t0019001k
fsdl.dir.camera=network-0038002t00370038.site-0037002x0038002t0019001j
fsdl.dir.cible=network-0038002t00370038.site-0037002x0038002t0019001m
fsdl.dir.meteo=network-0038002t00370038.site-0037002x0038002t0019001l
fsdl.dir.telescope=network-0038002t00370038.site-0037002x0038002t0019001i
```

Soit par exemple `~/.FrogansPlayer/developers/test/frogans-sites/menu/network-…001k/home.fsdl`. Chaque dossier reçoit aussi un `bk.png` (généré, ou le vôtre si déjà présent). `fsdl.site=test` est le nom utilisé dans les `address='test*slide'` des boutons du menu. Régénération forcée : `GET /fsdl/generate`. Laisser `fsdl.root` vide désactive l'écriture disque.

### Choix de la caméra affichée

Le site **camera** montre par défaut la première caméra. Pour en fixer une précise : `fsdl.camera_id=...`, ou via le **sélecteur du panneau Caméras** du tableau de bord (`PUT /fsdl/camera-selection`).

### Mode `-site1` (schéma site-1..site-4, sans météo)

En lançant avec l'argument `-site1` :

```bash
java -jar target/skyhub-1.0.jar -site1
```

les sites sont écrits sous des dossiers nommés `site-1`..`site-4` au lieu de `menu/camera/...`, et le menu pointe vers les sites par ces noms :

- `site-1/network-…001d/home.fsdl` → **menu** (boutons vers `test*site-2`, `test*site-3`, `test*site-4`)
- `site-2/network-…001e/home.fsdl` → **telescope**
- `site-3/network-…001f/home.fsdl` → **camera**
- `site-4/network-…001g/home.fsdl` → **cible**

La **météo est désactivée** dans ce mode. Tout le reste (auto-refresh 5 s, fond `bk.png`, image caméra dans le dossier du site) est identique. Sans l'argument, le mode par défaut (dossiers `menu/camera/telescope/cible/meteo`) s'applique.

## Note

Le doublon des GET au format FSDL v3 (Frogans) n'est pas inclus : la grammaire exacte du FSDL 3.0 n'étant pas connue avec certitude ici, générer des documents non conformes aurait été pire que rien. Un miroir XML générique des GET peut être ajouté facilement si besoin.
