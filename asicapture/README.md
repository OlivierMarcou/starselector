# ASI Capture

Pilotage de caméras ZWO ASI — Java 21, JNA, FlatLaf. Capture RAW16 → FITS, preview couleur dématricé, envoi du preview au serveur REST.

## Prérequis : SDK ZWO (bibliothèque native)

1. Télécharger l'« ASI Camera SDK » sur le site développeur de ZWO (zwoastro.com → Software → Developers).
2. Linux :
   ```bash
   sudo cp lib/x64/libASICamera2.so* /usr/local/lib/ && sudo ldconfig
   sudo cp lib/asi.rules /etc/udev/rules.d/ && sudo udevadm control --reload
   ```
   (les règles udev permettent l'accès USB sans root ; rebrancher la caméra)
3. Alternative sans installation : `java -Djna.library.path=/chemin/vers/lib/x64 -jar …`

Windows : placer `ASICamera2.dll` (x64) à côté du jar ou dans le PATH.

## Build & lancement

```bash
mvn package
java -jar target/asicapture-1.0.jar
```

## Fonctionnement

- **↻** détecte les caméras, sélection dans la liste (résolution + matrice Bayer affichées).
- **Expo / Gain / Offset**, **Capturer** = pose unique, **Boucle** = poses en continu.
- Chaque pose est enregistrée en **FITS 16 bits non dématricé** (RAW, en-têtes `BAYERPAT`, `EXPTIME`, `GAIN`, `OFFSET`, `DATE-OBS`) dans le dossier choisi.
- Le **preview** est dématricé (superpixel 2x2 : RAW intact, preview demi-résolution) avec étirement automatique (percentiles + gamma 0.5), affiché dans la fenêtre.
- Caméras refroidies : case **Refroidir** + température cible, lecture du capteur toutes les 5 s.
- Caméras mono : preview en niveaux de gris, pas de `BAYERPAT`.

## API REST

Si « Envoyer preview » est coché, après chaque pose :

`POST {base}/preview` (défaut `http://localhost:8080/api`)

```json
{
  "name": "ZWO_ASI2600MC_Pro_20260611_223000.fits",
  "camera": "ZWO ASI2600MC Pro",
  "date": "2026-06-11T22:30:05Z",
  "exposure_us": 30000000,
  "gain": 100,
  "offset": 30,
  "width": 3120,
  "height": 2088,
  "format": "jpeg",
  "data": "<jpeg en base64>"
}
```

Réponse attendue : code 2xx.
