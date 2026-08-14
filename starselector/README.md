# Star Selector

Carte du ciel nocturne — Java 21, JOGL (OpenGL), FlatLaf.

## Build & lancement

```bash
mvn package
java -jar target/starselector-1.0.jar
```

La première exécution nécessite Internet : les catalogues sont téléchargés puis mis en cache dans `~/.starselector`.

## Données (bases en ligne utilisées par les télescopes)

- **Étoiles** : Hipparcos (VizieR TAP, ~118 000 étoiles, mag ≤ ~12) en base, puis **Gaia DR3** (TAP ESAC) chargé à la demande par tuiles quand le champ < 6° et mag limite > 11.5 — jusqu'à magnitude 16.
- **Ciel profond** : OpenNGC (NGC + IC + addendum Messier) — galaxies, amas globulaires/ouverts, nébuleuses, nébuleuses planétaires.
- **Constellations** : lignes d3-celestial.
- **Planètes / Lune / Soleil** : éléments képlériens (Standish), Lune Meeus basse précision.
- **Astéroïdes & comètes** : éléments orbitaux récupérés en ligne (JPL Small-Body Database) au premier lancement — Cérès, Pallas, Junon, Vesta, Hygie, Éros, 1P/Halley, 2P/Encke, 12P, 67P, 103P.

## Contrôles

- **Glisser** : déplacement
- **Molette** : zoom (champ 0.05° à 120°)
- **Clic** : sélection de l'objet le plus proche
- **Recherche** : `M31`, `NGC 7000`, `Mars`, `Vega`, `67P`…
- **Curseur Mag** : magnitude limite des étoiles (6.0 → 16.0)

## API REST télescope

URL de base configurable dans la barre d'outils (défaut `http://localhost:8080/api`).

- `GET {base}/position` (interrogé toutes les 2 s) →
  ```json
  {"ra": 250.42, "dec": 36.46, "tracking": true, "name": "M13"}
  ```
  La position du télescope s'affiche en croix rouge sur la carte.
- `POST {base}/goto` (bouton **GOTO ➜**) et `POST {base}/sync` (bouton **SYNC** : « le télescope pointe en réalité ici », corrige le pointage sans casser l'alignement) ←
  ```json
  {"ra": 250.42, "dec": 36.46, "name": "M13"}
  ```

Coordonnées en degrés, J2000.
