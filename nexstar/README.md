# NexStar Pilot

Pilotage des montures **Celestron NexStar** (tous modèles : SE, Evolution, AVX, CPC, CGX, SLT, GPS…) — Java 21, jSerialComm, FlatLaf. Sert l'API REST utilisée par Star Selector.

## Branchement

Câble série sur le **port PC de la raquette** (RJ en bas de la raquette → RS-232/USB, ou câble USB direct sur les raquettes NexStar+ récentes). 9600 bauds, 8N1. Sous Linux le port apparaît en `/dev/ttyUSB0` ou `/dev/ttyACM0` (`sudo usermod -aG dialout $USER` si accès refusé).

## Build & lancement

```bash
mvn package
java -jar target/nexstar-pilot-1.0.jar
```

## Fonctionnement

- **Connecter** : détection du modèle et de la version de raquette, démarrage de l'API REST.
- **Mise en station** : lue en direct sur la monture (✔/✘). L'alignement se fait sur la raquette ; le logiciel sait quand il est bon et refuse GOTO/SYNC tant qu'il ne l'est pas.
- **Position** : RA/Dec interrogées chaque seconde, affichées et servies par l'API.
- **Suivi** : lecture et changement du mode (Arrêté / Alt-Az / EQ Nord / EQ Sud).
- **Heure** : affichage de l'heure de la monture + bouton « Régler à l'heure PC » (fuseau et heure d'été calculés automatiquement).
- **Lieu** : lecture des coordonnées GPS de la monture, correction par envoi lat/lon.
- **Pad manuel** : flèches à vitesse 1–9 (appui maintenu), bouton ■ = arrêt d'urgence (annule aussi un GOTO).
- **GOTO / SYNC manuels** par RA/Dec en degrés pour les tests.

> Conseil : régler heure et lieu **avant** la mise en station ; ensuite n'utiliser que SYNC pour affiner.

## API REST (contrat Star Selector)

Servie sur `http://localhost:8080/api` (port configurable).

- `GET /api/position` →
  ```json
  {"ra": 250.42, "dec": 36.46, "tracking": true, "aligned": true, "name": "NexStar Evolution"}
  ```
- `POST /api/goto` ← `{"ra": deg, "dec": deg, "name": "M13"}` — pointe l'objet (409 si non alignée).
- `POST /api/sync` ← même format — **« tu n'es pas là, tu es là »** : recale le pointage sur l'objet réellement visé, sans casser la mise en station ni le suivi (commande sync native NexStar, raquette ≥ 4.10).

Flux complet avec Star Selector : la carte affiche la croix rouge à la position de la monture (poll 2 s) ; clic sur un objet → **GOTO ➜** pour pointer, ou **SYNC** pour dire à la monture que c'est là qu'elle pointe réellement.

## Notes

- Les coordonnées NexStar sont en **JNow** (équinoxe de la date). L'écart avec J2000 est ≈ 0.3° en 2026 ; pour du centrage visuel le SYNC l'absorbe. Une conversion de précession pourra être ajoutée si besoin.
- Le sync précis nécessite une raquette en firmware ≥ 4.10 (toutes depuis ~2008).
