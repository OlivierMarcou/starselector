package cam.atik;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;

import java.util.ArrayList;
import java.util.List;

import static cam.atik.AtikLib.I;

public class Atik implements AutoCloseable {
    public final int index;
    public final String name;
    public Pointer h;
    public String model = "Atik";
    public int width, height;
    public double pixelX, pixelY;
    public boolean cooling;

    public static List<Atik> list() {
        var l = new ArrayList<Atik>();
        int n = I.ArtemisDeviceCount();
        for (int i = 0; i < n; i++) {
            if (!I.ArtemisDeviceIsCamera(i)) continue;
            byte[] b = new byte[64];
            I.ArtemisDeviceName(i, b);
            l.add(new Atik(i, Native.toString(b)));
        }
        return l;
    }

    Atik(int index, String name) { this.index = index; this.name = name; }

    public void open() {
        h = I.ArtemisConnect(index);
        if (h == null) throw new RuntimeException("Connexion impossible à " + name);
        var p = new AtikLib.Properties();
        chk(I.ArtemisProperties(h, p), "propriétés");
        model = Native.toString(p.Description).trim();
        width = p.nPixelsX;
        height = p.nPixelsY;
        pixelX = p.PixelMicronsX;
        pixelY = p.PixelMicronsY;
        var fl = new IntByReference(); var x = new IntByReference();
        cooling = I.ArtemisCoolingInfo(h, fl, x, x, x, x) == AtikLib.ARTEMIS_OK && (fl.getValue() & 1) != 0;
    }

    /** Pose bloquante : plein capteur, binning bin x bin. Retourne pixels 16 bits + dimensions {w,h}. */
    public short[] capture(double expS, int bin, int[] dims) throws InterruptedException {
        chk(I.ArtemisBin(h, bin, bin), "binning");
        chk(I.ArtemisSubframe(h, 0, 0, width, height), "fenêtrage");
        chk(I.ArtemisStartExposure(h, (float) expS), "démarrage pose");
        long end = System.currentTimeMillis() + (long) (expS * 1000) + 60_000;
        try {
            while (!I.ArtemisImageReady(h)) {
                if (System.currentTimeMillis() > end) throw new RuntimeException("timeout pose");
                Thread.sleep(Math.clamp((long) (expS * 20), 10, 200));
            }
        } catch (InterruptedException e) { I.ArtemisAbortExposure(h); throw e; }
        var x = new IntByReference(); var y = new IntByReference();
        var w = new IntByReference(); var hh = new IntByReference();
        var bx = new IntByReference(); var by = new IntByReference();
        chk(I.ArtemisGetImageData(h, x, y, w, hh, bx, by), "lecture image");
        int iw = w.getValue(), ih = hh.getValue();
        Pointer buf = I.ArtemisImageBuffer(h);
        if (buf == null) throw new RuntimeException("buffer image nul");
        short[] px = buf.getShortArray(0, iw * ih);
        dims[0] = iw; dims[1] = ih;
        return px;
    }

    /** État : -1 erreur, 0 idle, 1 attente, 2 pose, 3 lecture, 4 transfert, 5 purge. */
    public int state() { return I.ArtemisCameraState(h); }

    public Double temperature() {
        var t = new IntByReference();
        return I.ArtemisTemperatureSensorInfo(h, 1, t) == AtikLib.ARTEMIS_OK ? t.getValue() / 100.0 : null;
    }

    public void cool(boolean on, double targetC) {
        if (!cooling) return;
        if (on) chk(I.ArtemisSetCooling(h, (int) Math.round(targetC * 100)), "consigne froid");
        else I.ArtemisCoolerWarmUp(h);            // remontée douce en température
    }

    @Override public void close() { if (h != null) { I.ArtemisDisconnect(h); h = null; } }

    static void chk(int r, String op) { if (r != AtikLib.ARTEMIS_OK) throw new RuntimeException("Erreur Atik " + r + " (" + op + ")"); }
}
