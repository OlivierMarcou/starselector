# LX200 Pilot — Meade

Pilotage des montures **Meade LX200** motorisées deux axes (LX200 classique, LX200GPS, LX200-ACF, et toute monture Autostar/Audiostar : ETX, LX90…) — Java 21, jSerialComm, FlatLaf. Sert la même API REST que NexStar Pilot et iOptron Pilot : Star Selector s'y branche à l'identique.

## Branchement

Câble série sur le **port RS-232 de la raquette Autostar** (RJ → RS-232/USB) ou le panneau du LX200 classique. **9600 bauds** 8N1 par défaut (le LX200GPS peut être configuré plus vite, sélectionnable). Linux : `/dev/ttyUSB0`, groupe `dialout`.

## Build & lancement

```bash
mvn package
java -jar target/lx200-pilot-1.0.jar
```

## Fonctionnement

- **Connecter** : test par ACK (renvoie aussi le mode de monture alt-az / polaire / terrestre), bascule automatique en coordonnées haute précision (`:U#`), identification produit/firmware quand la raquette le permet.
- **Mise en station** : lue via `:GW#` sur les Autostar (alignée ou non + suivi actif). Le **LX200 classique** ne sait pas le communiquer : l'état affiche « non communiqué » et les GOTO/SYNC sont permis (la monture refuse d'elle-même sous l'horizon).
- **Position** : RA/Dec interrogées chaque seconde ; GOTO en cours détecté via `:D#`.
- **Suivi** : Sidéral / Lunaire / Arrêté (mode terrestre Autostar, le mode d'origine est restauré au retour).
- **Heure** : affichage date+heure+offset UTC de la monture, bouton « Régler à l'heure PC » (offset LX200 = heures à ajouter au local pour obtenir l'UTC, calculé automatiquement, heure d'été comprise).
- **Lieu** : lecture/écriture lat/lon — saisie en **longitude est** habituelle, conversion automatique vers la convention LX200 (ouest positif 0-360).
- **Pad manuel** : flèches aux vitesses Guide / Centrage / Recherche / Max, ■ = arrêt général (annule aussi un GOTO).

> Conseil : régler heure et lieu **avant** l'alignement ; ensuite n'utiliser que SYNC pour affiner.

## API REST (contrat Star Selector)

`http://localhost:8080/api` (port configurable).

- `GET /api/position` →
  ```json
  {"ra": 250.42, "dec": 36.46, "tracking": true, "aligned": true, "name": "LX200GPS v4.2g"}
  ```
- `POST /api/goto` ← `{"ra": deg, "dec": deg, "name": "M13"}` — `:MS#` ; l'erreur de la monture (cible sous l'horizon/limites) est remontée.
- `POST /api/sync` ← même format — **« tu n'es pas là, tu es là »** : `:CM#` recale le pointage sur l'objet réellement visé, sans casser l'alignement ni le suivi.

Depuis Star Selector : croix rouge = position de la monture, clic sur un objet → **GOTO ➜** ou **SYNC**.

## Notes

- Coordonnées en **JNow** (≈ 0.3° d'écart avec J2000 en 2026, absorbé par le SYNC).
- Sur Autostar, après réglage de la date la raquette répond « Updating Planetary Data » : géré automatiquement.
- Sur LX200 classique, `:GW#` et `:GVP#` n'existent pas : repli automatique, tout le reste fonctionne.
