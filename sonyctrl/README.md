# Contrôleur photo — astrophotographie (Sony A7S, Canon EOS)

Pilotage à distance d'appareils photo pour l'astrophoto au télescope — Java 21, Swing, FlatLaf. La mise au point reste manuelle (usage au foyer d'un télescope) ; l'application gère la visée, l'ISO, le temps de pose et le déclenchement, et envoie les previews à SkyHub.

## Boîtiers gérés

| Boîtier | Liaison | Visée écran | Poses longues |
|---|---|---|---|
| **Sony A7S** | WiFi (le boîtier crée un point d'accès) | oui (liveview MJPEG) | crans natifs |
| **Canon EOS 550D** | USB (gphoto2) | oui (`--capture-movie`) | **Bulb automatique au-delà de 30 s** |
| **Canon EOS 350D** | USB (gphoto2) | non (limite matérielle) | crans natifs |

Le 350D appartient à la série « old EOS » : le liveview n'existe pas sur ce matériel, il est donc désactivé proprement avec une infobulle explicative.

## Prérequis

- **JDK 21** et **Maven**.
- Pour les Canon : `sudo apt install gphoto2`. L'application libère automatiquement la caméra du montage gvfs qui bloquerait l'accès USB.
- Pour le Sony : activer *Menu → Application → Smart Remote* sur le boîtier, puis connecter le PC au WiFi de l'appareil. La découverte est automatique (SSDP).

## Build & lancement

```bash
mvn package
java -jar target/sonyctrl-1.0.jar
```

Le `maven-compiler-plugin` est épinglé en 3.13.0 : le défaut (3.1) ignore `maven.compiler.release` et provoque l'erreur *Source option 5 is no longer supported*.

## Utilisation

1. Choisir le boîtier, **Connecter**.
2. **Visée** : bouton *Démarrer la visée* (550D et A7S). Le réticule central aide à centrer un astre au télescope.
3. **Exposition** : contrôle façon ASICap — une combo de plage (µs / ms / s), un slider **logarithmique** continu dans cette plage, et une saisie libre. L'affichage indique la durée choisie **et le cran réel que le boîtier acceptera** (c'est celui-ci qui est appliqué).
4. **ISO** : liste des valeurs proposées par le boîtier.
5. **Déclencher** : la photo est téléchargée dans le dossier choisi. Sur le 550D, la visée redémarre automatiquement après la capture (400 ms de délai pour la libération USB).

## Intégration SkyHub

Si « Envoyer preview à SkyHub » est coché, après chaque pose l'application envoie `POST {base}/preview` avec le même contrat que les autres logiciels de capture de la suite :

```json
{"name":"...","camera":"Canon EOS 550D","camera_id":"Canon_EOS_550D","role":"imagerie",
 "date":"...","exposure_us":30000000,"gain":1600,"offset":0,
 "width":1056,"height":704,"format":"jpeg","data":"<base64>"}
```

L'ISO est transmis dans le champ `gain`. Le boîtier apparaît alors dans le tableau de bord SkyHub et dans le site Frogans `camera`, comme les caméras d'astronomie.

Si le fichier capturé est un RAW illisible par ImageIO (CR2, ARW), c'est la dernière trame de visée qui est envoyée comme preview — le RAW reste intact sur le disque.
