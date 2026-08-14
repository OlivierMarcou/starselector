# Star Selector — suite complète d'astronomie

Écosystème logiciel pour l'astronomie amateur : carte du ciel, pilotage de montures, contrôle de caméras et d'appareils photo, serveur central et sites Frogans, plus une version VR pour Meta Quest. Tout est en **Java 21** sauf la version VR (Unity/C#, contrainte de la plateforme Quest).

## Architecture

```
                       Star Selector (carte du ciel, JOGL/Swing)
                                  │  clic sur un astre → GOTO / SYNC
                                  ▼
   Caméras ─── previews ───►  SkyHub  (Spring Boot, port 8080)  ──► Pilote de monture (port 8081)
   (ASI, Atik, Audine,          │  relais REST + stockage previews      (NexStar / iOptron /
    i-Nova, reflex Sony/Canon)  │  + dashboard web + sites Frogans        LX200 / SynScan)
                                ▼
                     Dashboard web + 5 sites Frogans (FSDL 4.0)

   Star Selector VR (Meta Quest) ─── parle aussi à SkyHub via REST
   Sky Demo ─── fausse monture + fausses caméras pour tester sans matériel
```

Tous les modules communiquent par le **même contrat REST JSON** :
- `GET /api/position` → `{"ra","dec","tracking","aligned","name"}`
- `POST /api/goto` ← `{"ra","dec","name"}`
- `POST /api/sync` ← `{"ra","dec","name"}` (« recale sans casser l'alignement »)
- `POST /api/preview` ← image de caméra (JPEG base64 + métadonnées, `camera_id` + `role`)

## Modules

### Carte du ciel
- **starselector/** — Carte du ciel Java 21 (JOGL + Swing + FlatLaf). Étoiles Hipparcos/Gaia, OpenNGC, planètes, projection stéréographique, recherche, GOTO/SYNC. `mvn package` → `java -jar target/starselector-1.0.jar`.
- **StarSelectorVR/** — Version Meta Quest (Unity + C# + OpenXR). Voûte céleste immersive, sélection au contrôleur, GOTO/SYNC. À assembler dans Unity (voir son README).

### Serveur central
- **skyhub/** — Spring Boot. Relaie la monture, stocke les previews (jusqu'à 6 caméras), sert un dashboard web temps réel et cinq sites Frogans FSDL 4.0 (mode par défaut + mode `-site1`). `mvn package` → `java -jar target/skyhub-1.0.jar` (ou `... -site1`).

### Pilotes de monture (chacun sert l'API REST, à lancer sur le port 8081)
- **nexstar/** — Celestron NexStar (tous modèles, protocole série).
- **ioptron/** — iOptron CEM40 et gamme V3.10 (GEM/CEM).
- **lx200/** — Meade LX200 / LX200GPS / Autostar.
- **synscan/** — Sky-Watcher via raquette SynScan V3/V4/V5.

### Contrôle de caméras (capture + preview → SkyHub)
- **asicapture/** — ZWO ASI (SDK natif via JNA), FITS + dématriçage.
- **atikcapture/** — Atik 314L+ et gamme (SDK Artemis via JNA), refroidissement régulé.
- **audinecapture/** — Audine + EthernAude (détection réseau + driver natif).
- **inovacapture/** — i-Nova PLx (client INDI en Java pur).
- **sonyctrl/** — **Reflex/hybrides** : Sony A7S en WiFi (Sony Remote API, SSDP, liveview MJPEG), Canon EOS 550D et 350D en USB via gphoto2 (Bulb automatique au-delà de 30 s sur 550D). Contrôle d'exposition logarithmique façon ASICap, réticule de centrage.

### Test
- **skydemo/** — Fausse monture pilotable + fausses caméras générant de vraies images d'étoiles, pour faire tourner toute la chaîne sans matériel. Mode fenêtre ou `--headless`.

## Démarrage rapide (démo sans matériel)

```bash
# 1. serveur central
cd skyhub && mvn package && java -jar target/skyhub-1.0.jar &
# 2. simulateur monture + caméras (port 8081 par défaut)
cd skydemo && mvn package && java -jar target/sky-demo-1.0.jar
#    → cliquer « Démarrer la monture démo »
# 3. carte du ciel : champ API = http://localhost:8080/api
cd starselector && mvn package && java -jar target/starselector-1.0.jar
# 4. dashboard : http://localhost:8080/dashboard.html
```

## Prérequis communs

- **JDK 21** et **Maven** pour tous les modules Java.
- Les pilotes de caméras/montures nécessitent le SDK natif, `gphoto2` ou l'accès série correspondant (détaillé dans le README de chaque module).
- Sur le LAN, les clients pointent vers l'IP de la machine SkyHub, pas `localhost`.

Chaque dossier contient son propre README avec les détails d'installation, de branchement matériel et de configuration.
