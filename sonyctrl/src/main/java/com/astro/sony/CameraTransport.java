package com.astro.sony;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Abstraction d'un boîtier photo pilotable à distance.
 * Implémentations : SonyWifiTransport (A7S en AP/WiFi), SonyUsbTransport (Camera Remote SDK),
 * GPhoto2Transport (Canon EOS via le binaire gphoto2).
 */
public interface CameraTransport {

    String name();

    void connect() throws Exception;

    void disconnect();

    boolean isConnected();

    /** Valeurs ISO proposées par le boîtier ("100", "3200", "AUTO"…). */
    List<String> isoValues() throws Exception;

    /** Vitesses proposées par le boîtier ("1/250", "30\"", "BULB"…). */
    List<String> shutterValues() throws Exception;

    void setIso(String value) throws Exception;

    /** Règle la vitesse. La valeur doit provenir de shutterValues(). */
    void setShutter(String value) throws Exception;

    /** true si le boîtier peut fournir un flux de visée (liveview). */
    boolean supportsLiveview();

    /** Démarre le liveview ; chaque trame décodée est passée au consommateur. */
    void startLiveview(Consumer<BufferedImage> frameSink) throws Exception;

    void stopLiveview();

    /**
     * Déclenche une pose et récupère le fichier.
     * @param destDir dossier de destination
     * @return chemin du fichier enregistré, ou null si le boîtier garde l'image
     */
    Path capture(Path destDir) throws Exception;
}
