# Sky Demo — caméra & monture virtuelles

Fait tourner toute la chaîne **sans aucun matériel** : une fausse monture pilotable depuis la carte du ciel et une fausse caméra qui génère de vraies images d'étoiles, le tout servant exactement les mêmes contrats REST que les vrais pilotes. Java 21, FlatLaf.

## Build & lancement

```bash
mvn package
java -jar target/sky-demo-1.0.jar
```

## Mise en route complète (4 fenêtres)

1. **SkyHub** : `java -jar skyhub-1.0.jar` (port 8080). Configurer `mount.url=http://localhost:8081/api`.
2. **Sky Demo** : lancer, cliquer **Démarrer la monture démo** (port 8081). La monture répond désormais comme un vrai pilote.
3. **Star Selector** : champ API = `http://localhost:8080/api`. La croix rouge apparaît à la position de la monture démo.
4. Cliquer une étoile dans Star Selector → **GOTO ➜** : la monture démo glisse vers la cible (visible dans l'aperçu et sur la carte). **SYNC** recale instantanément.

Page web SkyHub `http://localhost:8080` : position en direct + galerie des previews.

## La monture démo

- Sert `GET /api/position`, `POST /api/goto`, `POST /api/sync` — contrat identique aux pilotes NexStar/iOptron/LX200/SynScan.
- **Bouge réellement** : un GOTO fait glisser la position à vitesse finie (≈6°/s) vers la cible ; le déplacement est visible sur la carte et dans l'aperçu.
- Suivi sidéral simulé : au repos la position est stable (la monture compense la rotation terrestre) ; suivi coupé, le champ défile.
- `aligned=true` en permanence : GOTO/SYNC toujours acceptés.

## La caméra démo

- Génère un champ d'étoiles **déterministe en fonction de la position pointée** : déplacer la monture change le champ. Étoiles à PSF gaussienne, magnitudes variées, fond de ciel, bruit photonique et de lecture dépendant du temps de pose.
- **Capturer maintenant** ou **pose auto** à intervalle réglable → envoie le preview à SkyHub (`POST /api/preview`, format identique à ASI Capture), visible dans la galerie web.
- L'aperçu central montre en direct le champ à la position courante, avec réticule.

## Mode sans interface (serveur/CI)

```bash
java -jar target/sky-demo-1.0.jar --headless 8081 http://localhost:8080/api 15
#                                            port  url SkyHub               intervalle s
```

Démarre la monture et envoie une pose toutes les 15 s, sans fenêtre — pratique pour tester SkyHub/Star Selector en continu.
