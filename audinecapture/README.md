# Audine Capture — EthernAude

Pilotage d'une caméra **Audine** (KAF-0400/0402/1602…) via le module **EthernAude** branché en RJ45 sur le LAN — Java 21, JNA, FlatLaf. Détection automatique de l'IP sur le réseau, capture FITS 16 bits, preview étiré, envoi du preview à SkyHub (même contrat qu'ASI Capture).

## Prérequis : le driver EthernAude

Le protocole UDP de l'EthernAude est implémenté dans le driver binaire du pack EthernAude (Cavadore/Gaillard, distribué via astrosurf.com/ethernaude — aujourd'hui surtout via les archives AudeLA/mecastronic) :

- Linux : `CCD_Driver.so` → le placer dans `/usr/local/lib` (+ `sudo ldconfig`) ou lancer avec `-Djna.library.path=/chemin/du/so`
- Windows : `CCD_Driver.dll` à côté du jar.

C'est le même driver qu'utilisent AudeLA et PRiSM ; ce programme l'appelle directement par son point d'entrée `AskForExecuteCCDCommand` (protocole `CLEF=VALEUR` documenté par libethernaude d'AudeLA).

## Build & lancement

```bash
mvn package
java -jar target/audine-capture-1.0.jar
```

## Détection sur le réseau

Bouton **🔍 Détecter** :
1. balayage parallèle du /24 de chaque interface réseau du PC (ping, ~2 s) ;
2. tentative `OPEN_Driver` sur chaque hôte vivant ;
3. l'EthernAude trouvée est affichée avec son nom système et son CCD, l'IP est pré-remplie.

L'IP reste saisissable à la main. Rappels matériels : EthernAude alimentée *avant* la détection, câble **croisé** si liaison directe PC↔EthernAude (sinon switch), et l'IP du module se configure initialement avec l'outil IPSetting du pack EthernAude — le PC doit être dans le même sous-réseau.

## Fonctionnement

- **Connecter** : `OPEN_Driver` vers l'IP (vitesse CAN 10 µs/px sûr ou 5 µs/px rapide, option obturateur inversé), lecture des infos CCD (nom, dimensions, bits, régulation de température éventuelle — AlAudine NT).
- **Capturer / Boucle** : pose en plein capteur avec **binning 1x1 à 4x4** et obturateur **Ouvert / Fermé (dark)** ; attente de fin de pose, lecture du CCD directement en mémoire, enregistrement **FITS 16 bits** (`EXPTIME`, `INSTRUME`, `DATE-OBS`).
- **Preview** : étirement automatique (percentiles + gamma 0.5) — l'Audine est monochrome, pas de dématriçage.
- **Température** : lue toutes les 10 s si le système la régule (AlAudine NT).

## API REST

Même contrat qu'ASI Capture : si « Envoyer preview » est coché, `POST {base}/preview` (défaut `http://localhost:8080/api`, SkyHub) avec
`{"name","camera","date","exposure_us","gain","offset","width","height","format":"jpeg","data":base64}`.

## Notes

- Exposition transmise au driver en millisecondes ; lecture d'un KAF-0400 ≈ 4–8 s selon la vitesse CAN.
- L'ordre des octets du buffer image est celui du driver natif : si la première image semble « bruitée en damier », me le signaler (inversion d'octets à ajouter).
- La datation GPS EventAude (`Get_JulianDate_beginLastExp`) est disponible dans le driver et peut être ajoutée aux en-têtes FITS si tu utilises une EventAude.
