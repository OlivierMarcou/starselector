package cam.eth;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;

import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static cam.eth.EthLib.I;

/** Pilotage d'une Audine via EthernAude. Exposition en ms, image 16 bits écrite dans un buffer fourni. */
public class EthernAude implements AutoCloseable {

    /** Réponse du driver : liste ordonnée + accès clé/valeur. */
    public static class Result {
        public final List<String> raw = new ArrayList<>();
        public boolean failed() { return !raw.isEmpty() && raw.get(0).equals("FAILED"); }
        public boolean has(String key) { return raw.stream().anyMatch(s -> s.equals(key) || s.startsWith(key + "=")); }
        public String get(String key) {
            for (String s : raw) if (s.startsWith(key + "=")) return s.substring(key.length() + 1);
            return null;
        }
        public int getInt(String key, int def) { try { return Integer.parseInt(get(key).trim()); } catch (Exception e) { return def; } }
        @Override public String toString() { return String.join(", ", raw); }
    }

    public String systemName = "EthernAude", ccdName = "Audine";
    public int width, height, bits = 16;
    public boolean tempRegul;
    boolean opened;

    /** Appel brut du driver (chaînes CLEF=VALEUR). */
    public static synchronized Result call(String... params) {
        var in = new EthLib.TParamCCD();
        var out = new EthLib.TParamCCD();
        var keep = new Memory[params.length];                 // évite le GC pendant l'appel
        in.NbreParam = params.length;
        for (int i = 0; i < params.length; i++) {
            byte[] b = params[i].getBytes();
            keep[i] = new Memory(b.length + 1);
            keep[i].write(0, b, 0, b.length);
            keep[i].setByte(b.length, (byte) 0);
            in.Param[i] = keep[i];
        }
        I.AskForExecuteCCDCommand(in, out);
        var r = new Result();
        for (int i = 0; i < Math.min(out.NbreParam, EthLib.MAXCOMMAND); i++) {
            Pointer p = out.Param[i];
            if (p == null) continue;
            r.raw.add(p.getString(0));
            EthLib.C.I.free(p);
        }
        return r;
    }

    static Result check(Result r, String op) {
        if (r.failed()) throw new RuntimeException(op + " : " + r);
        return r;
    }

    /** Ouvre le driver vers l'IP donnée. canSpeed : 0 = 5 µs/pixel, 4 = 10 µs/pixel. */
    public void open(String ip, int canSpeed, boolean shutterInvert) {
        String[] o = ip.trim().split("\\.");
        if (o.length != 4) throw new IllegalArgumentException("IP invalide : " + ip);
        check(call("GetDriverCCD_DLLinfos"), "GetDriverCCD_DLLinfos");
        Result r = check(call("OPEN_Driver",
                "ParamSetup1=" + Integer.parseInt(o[0]), "ParamSetup2=" + Integer.parseInt(o[1]),
                "ParamSetup3=" + Integer.parseInt(o[2]), "ParamSetup4=" + Integer.parseInt(o[3]),
                "ParamSetup5=192", "ParamSetup6=FALSE",
                "ParamSetup7=" + (shutterInvert ? "TRUE" : "FALSE"),
                "ParamSetup8=" + canSpeed), "OPEN_Driver (EthernAude allumée ? IP " + ip + " ?)");
        opened = true;
        if (r.get("SystemName") != null) systemName = r.get("SystemName");

        Result i = check(call("GetCCD_infos", "CCD#=1"), "GetCCD_infos");
        if (i.get("InfoCCD_NAME") != null) ccdName = i.get("InfoCCD_NAME");
        width = i.getInt("WidthPixels", 768);
        height = i.getInt("HeightPixels", 512);
        bits = i.getInt("BitPerPixels", 16);
        tempRegul = i.getInt("InfoCCD_HasRegulationTempCaps", 0) != 0;
    }

    /** Pose : exposition en secondes, plein capteur, binning bin x bin, obturateur ouvert ou fermé (dark). */
    public void startExposure(double expS, int bin, boolean shutterOpen) {
        check(call("InitExposure", "CCD#=1", "ClockMode=1",
                "Exposure=" + (int) (expS * 1000),
                "X1=1", "X2=" + width, "Y1=1", "Y2=" + height,
                "BinningX=" + bin, "BinningY=" + bin,
                "ShutterOpen=" + (shutterOpen ? 1 : 0)), "InitExposure");
    }

    public boolean exposureDone() {
        Result r = call("CCDStatus", "CCD#=1");
        return r.has("EXPOSURE_COMPLETED") || r.has("Idle");
    }

    public void abort() { call("AbortExposure", "CCD#=1"); }

    /** Lit l'image (après fin de pose) : le driver remplit le buffer, on attend la fin du transfert. */
    public short[] readout(int bin) throws InterruptedException {
        int w = width / bin, h = height / bin;
        var buf = new Memory((long) w * h * 2);
        check(call("StartReadoutCCD", "CCD#=1",
                String.format("ImageAddress=0x%x", Pointer.nativeValue(buf))), "StartReadoutCCD");
        long t0 = System.currentTimeMillis();
        while (call("CCDStatus", "CCD#=1").has("READOUT_in_PROGRESS")) {
            if (System.currentTimeMillis() - t0 > 120_000) throw new RuntimeException("timeout lecture");
            Thread.sleep(100);
        }
        short[] px = new short[w * h];
        buf.read(0, px, 0, px.length);
        return px;
    }

    public Double temperature() {
        Result r = call("GetCCD_tempe", "CCD#=1");
        try { return Double.parseDouble(r.raw.stream().filter(s -> s.contains("=")).findFirst().orElse("=").split("=")[1]); }
        catch (Exception e) { return null; }
    }

    @Override public void close() { if (opened) { call("CLOSE_Driver"); opened = false; } }

    // ------------------------------------------------------------------
    //  Détection sur le LAN : ping du /24 local en parallèle, puis
    //  tentative OPEN_Driver sur chaque hôte vivant.
    // ------------------------------------------------------------------
    public record Found(String ip, String name) {}

    public static List<Found> scan(Consumer<String> progress) throws Exception {
        var candidates = new LinkedHashSet<String>();
        for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!nif.isUp() || nif.isLoopback()) continue;
            for (InterfaceAddress ia : nif.getInterfaceAddresses()) {
                InetAddress a = ia.getAddress();
                if (a.getAddress().length != 4 || ia.getNetworkPrefixLength() < 16) continue;
                byte[] b = a.getAddress();
                String base = (b[0] & 0xFF) + "." + (b[1] & 0xFF) + "." + (b[2] & 0xFF) + ".";
                progress.accept("Balayage de " + base + "0/24…");
                var alive = new ConcurrentLinkedQueue<String>();
                try (var ex = Executors.newVirtualThreadPerTaskExecutor()) {
                    for (int i = 1; i <= 254; i++) {
                        String ip = base + i;
                        if (ip.equals(a.getHostAddress())) continue;
                        ex.submit(() -> {
                            try { if (InetAddress.getByName(ip).isReachable(250)) alive.add(ip); }
                            catch (Exception ignore) {}
                        });
                    }
                }
                candidates.addAll(alive);
            }
        }
        progress.accept(candidates.size() + " hôte(s) vivant(s) — test EthernAude…");
        var found = new ArrayList<Found>();
        for (String ip : candidates) {
            progress.accept("Test " + ip + "…");
            try {
                var e = new EthernAude();
                e.open(ip, 4, false);
                found.add(new Found(ip, e.systemName + " / " + e.ccdName));
                e.close();
            } catch (Exception ignore) {}
        }
        return found;
    }
}
