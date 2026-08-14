# SynScan Pilot — Sky-Watcher

Pilotage des montures **Sky-Watcher via raquette SynScan, toutes versions (V3, V4, V5)** : EQ6/EQ6-R, HEQ5, EQ5, EQ3, EQ8, AZ-EQ6, AZ-EQ5, AZ-GTi/AZ GoTo, Dobson GoTo, AllView… — Java 21, jSerialComm, FlatLaf. Sert la même API REST que les autres pilotes : Star Selector s'y branche à l'identique.

Le protocole SynScan est un dérivé du protocole NexStar : mêmes commandes de base, avec les spécificités Sky-Watcher gérées (codes modèles, format de version, côté de pilier, modes de suivi).

## Branchement

- **SynScan V3/V4** : câble série sur le port PC **RJ12 en bas de la raquette** (→ RS-232 ou adaptateur USB-série). 9600 bauds 8N1.
- **SynScan V5** : port **USB direct** de la raquette (série USB intégrée), même protocole.
- Linux : `/dev/ttyUSB0` ou `/dev/ttyACM0`, groupe `dialout`.
- La raquette doit être démarrée normalement (pas en mode PC-Direct, qui court-circuite la raquette vers les moteurs).

GOTO/SYNC précis : firmware raquette ≥ 3.36/3.37 (toutes les raquettes depuis ~2010 ; mise à jour possible via l'outil Sky-Watcher).

## Build & lancement

```bash
mvn package
java -jar target/synscan-pilot-1.0.jar
```

## Fonctionnement

- **Connecter** : test écho, identification du modèle de monture et de la version de firmware de la raquette.
- **Mise en station** : lue en direct (commande `J`) — ✔ quand l'alignement fait sur la raquette est terminé ; GOTO/SYNC refusés avant.
- **Position** : RA/Dec chaque seconde + **côté de pilier** (montures équatoriales).
- **Suivi** : Arrêté / Alt-Az / Équatorial / PEC, lu et modifiable.
- **Heure** : affichage + « Régler à l'heure PC » (fuseau et heure d'été automatiques).
- **Lieu** : lecture/correction lat/lon (la plupart des SynScan n'ont pas de GPS : c'est la bonne façon de corriger).
- **Pad manuel** : flèches vitesses 1–9 (appui maintenu), ■ = arrêt (annule aussi un GOTO).

> Conseil : régler heure et lieu **avant** la mise en station ; ensuite n'utiliser que SYNC pour affiner.

## API REST (contrat Star Selector)

`http://localhost:8080/api` (port configurable).

- `GET /api/position` →
  ```json
  {"ra": 250.42, "dec": 36.46, "tracking": true, "aligned": true, "name": "EQ6"}
  ```
- `POST /api/goto` ← `{"ra": deg, "dec": deg, "name": "M13"}` — 409 si non alignée.
- `POST /api/sync` ← même format — **« tu n'es pas là, tu es là »** : recale le pointage sur l'objet réellement visé, sans casser la mise en station ni le suivi.

Depuis Star Selector : croix rouge = position de la monture, clic sur un objet → **GOTO ➜** ou **SYNC**.

## Notes

- Coordonnées en **JNow** (≈ 0.3° d'écart avec J2000 en 2026, absorbé par le SYNC).
- Ce pilote parle à la **raquette**. Pour un pilotage EQDirect (sans raquette, protocole moteur Sky-Watcher) ou via le module Wi-Fi SynScan (UDP 11880), c'est un autre protocole — faisable dans un second temps si besoin.
