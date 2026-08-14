package cam.asi;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.NativeLongByReference;

import java.util.ArrayList;
import java.util.List;

import static cam.asi.ASILib.I;

public class Camera implements AutoCloseable {
    public static final int GAIN = 0, EXPOSURE = 1, OFFSET = 5, TEMPERATURE = 8, TARGET_TEMP = 16, COOLER_ON = 17;
    static final int RAW16 = 2;
    static final String[] BAYER = {"RGGB", "BGGR", "GRBG", "GBRG"};

    public final int id, width, height;
    public final String name, bayer;
    public final boolean color, cooler;

    public static List<Camera> list() {
        var l = new ArrayList<Camera>();
        int n = I.ASIGetNumOfConnectedCameras();
        for (int i = 0; i < n; i++) {
            var info = new ASILib.CameraInfo();
            if (I.ASIGetCameraProperty(info, i) == 0) l.add(new Camera(info));
        }
        return l;
    }

    Camera(ASILib.CameraInfo c) {
        id = c.CameraID;
        name = Native.toString(c.Name);
        width = c.MaxWidth.intValue();
        height = c.MaxHeight.intValue();
        color = c.IsColorCam != 0;
        cooler = c.IsCoolerCam != 0;
        bayer = color ? BAYER[c.BayerPattern & 3] : null;
    }

    public void open() {
        chk(I.ASIOpenCamera(id), "ouverture");
        chk(I.ASIInitCamera(id), "init");
        chk(I.ASISetROIFormat(id, width, height, 1, RAW16), "format RAW16");
    }

    public void set(int ctrl, long v) { chk(I.ASISetControlValue(id, ctrl, new NativeLong(v), 0), "réglage " + ctrl); }

    public long get(int ctrl) {
        var v = new NativeLongByReference(); var a = new IntByReference();
        I.ASIGetControlValue(id, ctrl, v, a);
        return v.getValue().longValue();
    }

    public double temperature() { return get(TEMPERATURE) / 10.0; }

    public void cool(boolean on, int targetC) {
        if (!cooler) return;
        if (on) set(TARGET_TEMP, targetC);
        set(COOLER_ON, on ? 1 : 0);
    }

    /** Pose unique bloquante. Retourne les pixels RAW16 (valeurs non signées dans des short). */
    public short[] capture(long expUs, int gain, int offset) throws InterruptedException {
        set(EXPOSURE, expUs);
        set(GAIN, gain);
        set(OFFSET, offset);
        chk(I.ASIStartExposure(id, 0), "démarrage pose");
        var st = new IntByReference(1);
        try {
            while (true) {
                chk(I.ASIGetExpStatus(id, st), "statut");
                if (st.getValue() == 2) break;
                if (st.getValue() == 3) throw new RuntimeException("pose échouée");
                Thread.sleep(Math.clamp(expUs / 20000, 5, 200));
            }
        } catch (InterruptedException e) { I.ASIStopExposure(id); throw e; }
        long size = (long) width * height * 2;
        var buf = new Memory(size);
        chk(I.ASIGetDataAfterExp(id, buf, new NativeLong(size)), "lecture image");
        short[] px = new short[width * height];
        buf.read(0, px, 0, px.length);
        return px;
    }

    @Override public void close() { I.ASIStopExposure(id); I.ASICloseCamera(id); }

    static void chk(int r, String op) { if (r != 0) throw new RuntimeException("Erreur ASI " + r + " (" + op + ")"); }
}
