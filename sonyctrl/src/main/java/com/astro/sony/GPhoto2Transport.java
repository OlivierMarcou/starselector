package com.astro.sony;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Transport USB générique via le binaire gphoto2 (libgphoto2).
 * Cible ici les reflex Canon EOS, mais fonctionne avec tout boîtier supporté.
 *
 * Différences modèles gérées :
 *  - 550D : driver ptp2, liveview (--capture-movie) + Bulb pour les poses > 30 s.
 *  - 350D : série "old EOS" (driver canon), capture seule, PAS de liveview (limite matérielle).
 *
 * Choix d'implémentation : on pilote le CLI gphoto2 (robuste, pas de JNI).
 */
public final class GPhoto2Transport implements CameraTransport {

    public enum Model {
        CANON_550D("Canon EOS 550D", true, true),
        CANON_350D("Canon EOS 350D", false, false);
        final String label;
        final boolean liveview, bulb;
        Model(String l, boolean lv, boolean b) { label = l; liveview = lv; bulb = b; }
        @Override public String toString() { return label; }
    }

    private static final int BULB_THRESHOLD_S = 30;
    private static final String CFG_ISO = "iso";
    private static final String CFG_SHUTTER = "shutterspeed";

    private final Model model;
    private Process movieProc;
    private Thread movieThread;
    private volatile boolean liveRunning;
    private volatile boolean connected;
    /** Mémorisé pour pouvoir relancer le liveview après une capture. */
    private Consumer<BufferedImage> frameSink;
    private double pendingBulbSeconds;   // > 0 si la pose demandée passe en Bulb

    public GPhoto2Transport(Model model) { this.model = model; }

    @Override public String name() { return model.label; }

    @Override public void connect() throws Exception {
        if (which("gphoto2") == null)
            throw new IllegalStateException("gphoto2 introuvable. Installez-le : sudo apt install gphoto2");
        // Libère la caméra d'un éventuel montage gvfs qui bloquerait l'accès direct.
        killGvfs();
        String out = exec(10, "gphoto2", "--auto-detect");
        if (out == null || !out.toLowerCase().contains("canon"))
            throw new IllegalStateException("Aucun boîtier Canon détecté en USB.");
        connected = true;
    }

    private static void killGvfs() {
        try { new ProcessBuilder("pkill", "-f", "gvfsd-gphoto2").start().waitFor(2, TimeUnit.SECONDS); }
        catch (Exception ignore) {}
        try { new ProcessBuilder("pkill", "-f", "gvfs-gphoto2-volume-monitor").start().waitFor(2, TimeUnit.SECONDS); }
        catch (Exception ignore) {}
    }

    @Override public void disconnect() { stopLiveview(); connected = false; }

    @Override public boolean isConnected() { return connected; }

    @Override public List<String> isoValues() throws Exception { return listChoices(CFG_ISO); }

    @Override public List<String> shutterValues() throws Exception { return listChoices(CFG_SHUTTER); }

    /** Parse la sortie de --get-config : lignes "Choice: 3 400". */
    private List<String> listChoices(String cfg) throws Exception {
        var out = new ArrayList<String>();
        String s = exec(15, "gphoto2", "--get-config", cfg);
        if (s == null) return out;
        for (String line : s.split("\n")) {
            line = line.trim();
            if (line.startsWith("Choice:")) {
                String[] p = line.split("\\s+", 3);
                if (p.length == 3) out.add(p[2].trim());
            }
        }
        return out;
    }

    @Override public void setIso(String value) throws Exception {
        exec(15, "gphoto2", "--set-config", CFG_ISO + "=" + value);
    }

    @Override public void setShutter(String value) throws Exception {
        double sec = parseSeconds(value);
        // Au-delà du seuil, on bascule en Bulb (si le modèle le permet) et on chronomètre nous-mêmes.
        if (model.bulb && sec > BULB_THRESHOLD_S) {
            pendingBulbSeconds = sec;
            exec(15, "gphoto2", "--set-config", CFG_SHUTTER + "=bulb");
        } else {
            pendingBulbSeconds = 0;
            exec(15, "gphoto2", "--set-config", CFG_SHUTTER + "=" + value);
        }
    }

    /** "1/250" -> 0.004 ; "30\"" ou "30s" -> 30 ; "120" -> 120. */
    static double parseSeconds(String v) {
        try {
            String s = v.trim().replace("\"", "").replace("s", "");
            if (s.contains("/")) {
                String[] p = s.split("/");
                return Double.parseDouble(p[0]) / Double.parseDouble(p[1]);
            }
            return Double.parseDouble(s);
        } catch (Exception e) { return 0; }
    }

    @Override public boolean supportsLiveview() { return model.liveview; }

    @Override public void startLiveview(Consumer<BufferedImage> sink) throws Exception {
        if (!model.liveview || liveRunning) return;
        this.frameSink = sink;
        movieProc = new ProcessBuilder("gphoto2", "--capture-movie", "--stdout")
                .redirectErrorStream(false).start();
        liveRunning = true;
        movieThread = new Thread(() -> readMjpegStream(movieProc.getInputStream(), sink), "gphoto2-liveview");
        movieThread.setDaemon(true);
        movieThread.start();
    }

    /** Découpe un flux MJPEG brut sur les marqueurs SOI (FFD8) / EOI (FFD9). */
    private void readMjpegStream(InputStream in, Consumer<BufferedImage> sink) {
        var buf = new ByteArrayOutputStream(1 << 20);
        int prev = -1, b;
        boolean inFrame = false;
        try {
            while (liveRunning && (b = in.read()) >= 0) {
                if (!inFrame) {
                    if (prev == 0xFF && b == 0xD8) { inFrame = true; buf.reset(); buf.write(0xFF); buf.write(0xD8); }
                } else {
                    buf.write(b);
                    if (prev == 0xFF && b == 0xD9) {
                        BufferedImage img = ImageIO.read(new ByteArrayInputStream(buf.toByteArray()));
                        if (img != null) sink.accept(img);
                        inFrame = false;
                    }
                }
                prev = b;
            }
        } catch (Exception ignore) { }
    }

    @Override public void stopLiveview() {
        liveRunning = false;
        if (movieProc != null) { movieProc.destroy(); movieProc = null; }
        if (movieThread != null) movieThread.interrupt();
    }

    @Override public Path capture(Path destDir) throws Exception {
        boolean wasLive = liveRunning;
        stopLiveview();
        // Le boîtier a besoin d'un instant pour libérer l'interface USB après le liveview.
        if (wasLive) Thread.sleep(400);

        Files.createDirectories(destDir);
        String pattern = destDir.resolve("%Y%m%d_%H%M%S.%C").toString();
        try {
            if (pendingBulbSeconds > 0) {
                // Pose Bulb chronométrée : on maintient l'obturateur ouvert le temps voulu.
                int ms = (int) Math.round(pendingBulbSeconds * 1000);
                exec(Math.max(30, (int) pendingBulbSeconds + 30),
                        "gphoto2", "--set-config", "bulb=1",
                        "--wait-event=" + ms + "ms",
                        "--set-config", "bulb=0",
                        "--wait-event-and-download=5s",
                        "--filename", pattern);
            } else {
                exec(60, "gphoto2", "--capture-image-and-download", "--filename", pattern);
            }
            return newestFile(destDir);
        } finally {
            // Redémarrage automatique du liveview après capture (550D).
            if (wasLive && frameSink != null) {
                Thread.sleep(400);
                try { startLiveview(frameSink); } catch (Exception ignore) {}
            }
        }
    }

    private static Path newestFile(Path dir) throws Exception {
        try (var s = Files.list(dir)) {
            return s.filter(Files::isRegularFile)
                    .max(java.util.Comparator.comparingLong(p -> p.toFile().lastModified()))
                    .orElse(null);
        }
    }

    private static String which(String cmd) {
        try {
            Process p = new ProcessBuilder("which", cmd).start();
            String out = new String(p.getInputStream().readAllBytes()).trim();
            p.waitFor(3, TimeUnit.SECONDS);
            return out.isEmpty() ? null : out;
        } catch (Exception e) { return null; }
    }

    private static String exec(int timeoutSec, String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) { p.destroyForcibly(); throw new IllegalStateException("gphoto2 : délai dépassé"); }
        return out;
    }
}
