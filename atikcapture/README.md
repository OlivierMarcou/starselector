# Atik Capture — 314L+ et autres Atik

Pilotage des caméras **Atik** via le SDK officiel (API Artemis) — testé pour la **314L+ Mono** (Sony ICX285AL, 1392x1040, refroidie), compatible avec toute la gamme Atik gérée par `libatikcameras` — Java 21, JNA, FlatLaf. Capture FITS 16 bits, preview étiré, envoi du preview à SkyHub (même contrat qu'ASI Capture).

## Prérequis : SDK Atik (bibliothèque native)

Au choix :
- Paquet INDI : `sudo add-apt-repository ppa:mutlaqja/ppa && sudo apt install libatik` (installe `libatikcameras.so` + règles udev `99-atik.rules`), ou
- SDK Atik officiel téléchargé sur atik-cameras.com (section développeurs) : copier `libatikcameras.so` dans `/usr/local/lib` + `sudo ldconfig`, et les règles udev pour l'accès USB sans root (rebrancher la caméra).
- Alternative : `java -Djna.library.path=/chemin/vers/lib -jar …`

Windows : `AtikCameras.dll` (x64) à côté du jar.

## Build & lancement

```bash
mvn package
java -jar target/atik-capture-1.0.jar
```

## Fonctionnement

- **↻** détecte les caméras Atik branchées, sélection dans la liste (modèle, résolution, taille des pixels, refroidissement).
- **Expo / Bin 1x1–4x4 / Capturer / Boucle** : pose plein capteur, attente `ImageReady`, lecture du buffer 16 bits.
- Chaque pose est enregistrée en **FITS 16 bits** (`EXPTIME`, `INSTRUME`, `DATE-OBS`) dans le dossier choisi.
- **Preview** monochrome avec étirement automatique (percentiles + gamma 0.5) — la 314L+ est mono ; pour une Atik couleur le dématriçage est à ajouter (me demander).
- **Refroidissement** : case Refroidir + consigne en °C (la 314L+ régule), décocher = **réchauffement progressif** (`CoolerWarmUp`, protège le CCD). Température lue toutes les 5 s.
- La 314L+ n'a pas d'obturateur mécanique : les darks se font en couvrant le tube.

## API REST

Même contrat qu'ASI Capture : si « Envoyer preview » est coché, `POST {base}/preview` (défaut `http://localhost:8080/api`, SkyHub) avec
`{"name","camera","date","exposure_us","gain","offset","width","height","format":"jpeg","data":base64}`.

## Notes

- Températures et consignes en centi-degrés côté SDK, converties automatiquement.
- L'API Artemis couvre aussi les roues à filtres internes Atik (EFW) : ajout possible si besoin.
