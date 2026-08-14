# iOptron Pilot — CEM40

Pilotage des montures **iOptron** protocole V3.10 (CEM40/CEM40-EC, GEM28/45, CEM26, CEM70, CEM120, iEQ30 Pro…) — Java 21, jSerialComm, FlatLaf. Sert la même API REST que NexStar Pilot : Star Selector s'y branche à l'identique.

## Branchement

Câble sur le **port RS-232 de la monture** (RJ9 4 broches → USB-série) ou port USB de la monture. **115200 bauds** 8N1 (9600 sélectionnable pour les anciens modèles). Linux : `/dev/ttyUSB0`, groupe `dialout`.

## Build & lancement

```bash
mvn package
java -jar target/ioptron-pilot-1.0.jar
```

## Fonctionnement

- **Connecter** : identification du modèle (`:MountInfo#`) et du firmware, démarrage de l'API REST.
- **État système** lu en continu : parquée / position zéro / suivi (PEC on-off) / GOTO / autoguidage / retournement au méridien. Côté de pilier affiché avec la position.
- **Mise en station** : sur une monture équatoriale elle est physique (viseur polaire ou iPolar) — la monture ne peut pas la « valider ». Le logiciel considère la monture opérationnelle dès qu'elle est déparquée, et refuse GOTO/SYNC quand elle est parquée.
- **GPS** : état affiché (fix / sans fix / absent). La CEM40 n'a pas de GPS intégré : bouton « Régler à l'heure PC » (UTC + fuseau + heure d'été calculés) et correction du lieu par lat/lon.
- **Suivi** : Arrêté / Sidéral / Lunaire / Solaire / King, lu et modifiable.
- **Parc** : Parquer / Déparquer / retour Position zéro.
- **Pad manuel** vitesses 1–9 (appui maintenu), ■ = arrêt (annule aussi un GOTO).

> Conseil : régler heure et lieu **avant** la session ; ensuite n'utiliser que SYNC pour affiner le pointage.

## API REST (contrat Star Selector)

`http://localhost:8080/api` (port configurable).

- `GET /api/position` →
  ```json
  {"ra": 250.42, "dec": 36.46, "tracking": true, "aligned": true, "name": "CEM40", "status": "suivi (PEC off)"}
  ```
  (`aligned` = monture déparquée)
- `POST /api/goto` ← `{"ra": deg, "dec": deg, "name": "M13"}` — `:MS1#`, 409 si parquée, erreur si cible sous les limites.
- `POST /api/sync` ← même format — **« tu n'es pas là, tu es là »** : `:CM#` recale le pointage sur l'objet réellement visé, sans toucher au suivi ni à la mise en station physique.

Depuis Star Selector : croix rouge = position de la monture, clic sur un objet → **GOTO ➜** ou **SYNC**.

## Notes

- Coordonnées en **JNow** (≈ 0.3° d'écart avec J2000 en 2026, absorbé par le SYNC).
- Unités protocole : RA/Dec/lon/lat en 0.01″, temps en millisecondes depuis J2000 UTC.
- Le SYNC iOptron est limité par le firmware à quelques degrés autour de la position courante : faire d'abord le GOTO, centrer à la raquette ou au pad, puis SYNC.
