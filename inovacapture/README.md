# iNova Capture — client INDI

Pilotage des caméras **i-Nova PLx (PLA-M, PLA-C, PLB, PLC, NBC…)** via le driver INDI officiel i-Nova — Java 21, client INDI pur (aucune dépendance native), FlatLaf. Capture FITS + preview couleur dématricé + envoi du preview à SkyHub, comme ASI Capture.

## Pourquoi INDI ?

i-Nova ne publie pas de SDK documenté, mais fournit un **driver INDI Linux officiel** (`indi_inovaplx`, paquets .deb x86/x64/ARM, sur le site i-Nova / pages INDI) qui couvre toute la gamme, mono et couleur. Ce programme est un client INDI : il fonctionne donc aussi avec **n'importe quelle autre caméra INDI** (utile pour tester).

## Prérequis

```bash
# installer le paquet i-Nova (.deb téléchargé chez i-Nova/M42 Optic) puis :
sudo apt install indi-bin            # indiserver
indiserver -v indi_inovaplx_ccd      # lancer le driver
```

## Build & lancement

```bash
mvn package
java -jar target/inova-capture-1.0.jar
```

## Fonctionnement

- **Connecter** : se connecte à `indiserver` (défaut `localhost:7624`), découvre les caméras, connecte la caméra sélectionnée et active la réception des images.
- **Expo / Capturer / Boucle** : pose via `CCD_EXPOSURE`, image reçue en **FITS** (BLOB INDI) et enregistrée telle quelle dans le dossier choisi.
- **Réglages caméra** : le panneau de droite liste automatiquement **toutes les propriétés numériques** du driver (gain, niveau de noir, vitesse USB…) — éditables directement dans la table, quel que soit le nom que le driver leur donne.
- **Preview** : FITS décodé (8/16 bits), dématricé en superpixel si l'en-tête `BAYERPAT` est présent (PLA-C et autres couleurs), niveaux de gris sinon (PLA-M), étirement automatique, affiché et envoyé à SkyHub.

## API REST

Même contrat qu'ASI Capture : si « Envoyer preview » est coché, `POST {base}/preview` (défaut `http://localhost:8080/api`, SkyHub) avec
`{"name","camera","date","exposure_us","gain","offset","width","height","format":"jpeg","data":base64}`.

## Notes

- Le driver i-Nova lit en 12 bits ; les images arrivent en FITS 16 bits.
- Les retours d'expérience signalent des caprices selon les modèles (exposition/gain parfois ignorés sur certains firmwares) : c'est le driver i-Nova lui-même, pas le client. En cas de souci, tester d'abord avec KStars/Ekos pour isoler.
- Alternative pour la **PLA-M uniquement** : un protocole USB rétro-ingéniéré existe (projet PlamDriver) permettant un pilotage direct sans INDI (640x480, gain 0-1023, niveau de noir). Portage possible en JNA/usb4java si tu veux te passer d'indiserver — mais limité à ce seul modèle mono.
