# Star Selector VR — Meta Quest (Unity + OpenXR)

Portage VR de Star Selector pour Meta Quest 2/3/Pro. La voûte céleste est immersive autour du spectateur ; on vise un astre avec le contrôleur, on le sélectionne, et on envoie GOTO/SYNC à SkyHub (ou directement à un pilote de monture). Reprend la logique astronomique de la version desktop (catalogues Hipparcos/OpenNGC, calcul du système solaire, client REST).

## Ce qui est fourni

Tout le code C# et la configuration des packages. **À assembler dans Unity** (la scène, les prefabs et les matériaux se créent dans l'éditeur — ils ne peuvent pas être générés hors Unity).

```
Assets/Scripts/
  StarSelectorApp.cs          orchestrateur (à mettre sur un GameObject "App")
  Astro/AstroMath.cs          portage de Astro.java (+ ToCelestial pour la 3D)
  Astro/SolarSystem.cs        portage de SolarSystem.java (Soleil/Lune/planètes)
  Catalog/Catalogs.cs         Hipparcos + OpenNGC + constellations (UnityWebRequest + cache)
  Net/TelescopeClient.cs      client REST SkyHub (position 2 s, goto, sync)
  Render/SkyDomeRenderer.cs   voûte : étoiles (mesh de points), DSO, constellations, corps
  Render/Billboard.cs         (dans SkyDomeRenderer.cs) quads face caméra
  Render/StarPoints.shader    shader additif pour les étoiles
  Interaction/SkyPointer.cs   sélection au rayon du contrôleur
  UI/HudPanel.cs              panneau world-space (sélection, télescope, mag, GOTO/SYNC)
Packages/manifest.json        XR + OpenXR Meta + URP + Input System
```

## Prérequis

- **Unity 2022.3 LTS** ou **Unity 6** (testé contre les versions des packages du manifest).
- Modules **Android Build Support** (SDK, NDK, OpenJDK) installés via Unity Hub.

## Mise en place (une fois)

1. Créer un projet Unity 3D (URP), puis remplacer `Packages/manifest.json` par celui fourni et laisser Unity résoudre les packages.
2. **Project Settings → XR Plug-in Management** : installer, onglet Android → cocher **OpenXR**, puis dans **OpenXR → Interaction Profiles** ajouter *Oculus Touch Controller Profile*, et activer le groupe de features **Meta Quest Support**.
3. **Player Settings (Android)** : Minimum API Level 32+, Scripting Backend **IL2CPP**, ARM64 coché, Color Space **Linear**, orientation Landscape.
4. Internet : `Player Settings → Android → Internet Access = Require` (pour le premier téléchargement des catalogues).

## Montage de la scène

1. Supprimer la caméra par défaut, ajouter un **XR Origin (VR)** (clic droit dans la hiérarchie → XR → XR Origin (VR)). Il fournit la caméra œil + les deux contrôleurs.
2. Créer un GameObject vide **App** et y mettre `StarSelectorApp`. Y ajouter aussi (ou sur des enfants) : `Catalogs`, `SkyDomeRenderer`, `TelescopeClient`.
3. **Matériaux** :
   - `StarMaterial` : nouveau matériau utilisant `StarSelector/StarPoints`.
   - `LineMaterial` : `Sprites/Default` ou un Unlit transparent.
   - `BillboardMaterial` : Unlit/Transparent avec une petite texture de halo (cercle flou). La couleur est surchargée par code.
   - Les assigner sur le composant `SkyDomeRenderer`.
4. **Pointeur** : sur le contrôleur droit du XR Origin, ajouter `SkyPointer`. Renseigner `RayOrigin` (le transform du contrôleur droit), `Sky` (le SkyDomeRenderer) et `RayVisual` (un LineRenderer fin sur le même objet).
5. **HUD** : créer un **Canvas** en *Render Mode: World Space*, le réduire (échelle ~0.001) et le parenter au contrôleur gauche, légèrement au-dessus du poignet. Y placer les `Text` (sélection, télescope, statut), un `Slider` (magnitude) et trois `Button` (GOTO, SYNC, Effacer). Ajouter `HudPanel` sur le Canvas et glisser toutes les références (Pointer, Telescope, Sky, et les éléments UI).
6. Sur `StarSelectorApp`, renseigner `ApiBase` (par défaut `http://localhost:8080/api` — mettre l'IP de la machine SkyHub sur le réseau local, ex. `http://192.168.1.20:8080/api`, car le casque n'est pas sur localhost).

## Entrée (gâchette de sélection)

`SkyPointer` lit par défaut `Input.GetButtonDown("Fire1")`. Avec le **XR Interaction Toolkit** (recommandé), relier plutôt une *InputActionReference* sur le trigger droit et faire :

```csharp
pointer.SelectPressedOverride = () => triggerAction.action.WasPressedThisFrame();
```

(à mettre dans un petit script de liaison, ou exposer l'action dans HudPanel).

## Réseau

Le Quest doit joindre SkyHub sur le LAN : utilise l'IP de la machine, pas `localhost`. SkyHub autorise déjà le CORS, et le client VR fait des requêtes natives (pas de souci d'origine). GOTO/SYNC utilisent le même contrat que la version desktop.

## Build APK

`File → Build Settings → Android → Switch Platform`, brancher le Quest (mode développeur activé), **Build And Run**. Au premier lancement, autoriser l'accès réseau ; les catalogues se téléchargent puis sont mis en cache dans le stockage persistant de l'app.

## Limites connues / pistes

- Les petits corps (astéroïdes/comètes) ne sont pas inclus dans cette version VR (ils nécessitaient des appels JPL ; on peut les faire relayer par SkyHub si besoin).
- Le rendu des étoiles utilise `PSIZE` (taille de point), bien supporté sur GLES3/Quest ; si tu préfères des halos texturés, on peut basculer en mesh de quads instanciés.
- La précession J2000→JNow n'est pas appliquée (écart ~0.3° en 2026, absorbé par le SYNC), comme sur desktop.
