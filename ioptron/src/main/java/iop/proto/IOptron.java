package iop.proto;

import com.fazecast.jSerialComm.SerialPort;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Map;

/**
 * Protocole iOptron CommandSet V3.10 (CEM40/GEM45/CEM26/CEM70/CEM120…).
 * Port RS-232 de la monture, 115200 8N1. Commandes ":xxx#".
 * Unités : RA/Dec/lon/lat en 0.01 seconde d'arc ; temps en ms depuis J2000 UTC.
 */
public class IOptron implements AutoCloseable {
    static final Map<String, String> MODELS = Map.ofEntries(
            Map.entry("0026", "CEM26"), Map.entry("0027", "CEM26-EC"),
            Map.entry("0028", "GEM28"), Map.entry("0029", "GEM28-EC"),
            Map.entry("0030", "iEQ30 Pro"), Map.entry("0040", "CEM40"), Map.entry("0041", "CEM40-EC"),
            Map.entry("0043", "GEM45"), Map.entry("0044", "GEM45"), Map.entry("0045", "GEM45-EC"),
            Map.entry("0070", "CEM70"), Map.entry("0071", "CEM70-EC"),
            Map.entry("0120", "CEM120"), Map.entry("0121", "CEM120-EC"), Map.entry("0122", "CEM120-EC2"));

    static final long J2000_MS = 946684800000L;            // 2000-01-01T00:00:00Z
    public static final String[] SYS_STATUS = {
            "à l'arrêt (hors position zéro)", "suivi (PEC off)", "GOTO en cours", "autoguidage",
            "retournement au méridien", "suivi (PEC on)", "parquée", "position zéro"};

    SerialPort port;

    /** Dernier état système lu via status(). */
    public volatile int sysStatus = -1, gps, trackRate, arrowRate, hemisphere;
    public volatile double lonDeg, latDeg;

    public static String[] ports() {
        return Arrays.stream(SerialPort.getCommPorts()).map(SerialPort::getSystemPortPath).toArray(String[]::new);
    }

    public synchronized void connect(String path, int baud) throws IOException {
        close();
        port = SerialPort.getCommPort(path);
        port.setComPortParameters(baud, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
        port.setComPortTimeouts(SerialPort.TIMEOUT_READ_BLOCKING, 3000, 3000);
        if (!port.openPort()) throw new IOException("Impossible d'ouvrir " + path);
        if (model().isEmpty()) throw new IOException("Pas de réponse iOptron sur " + path);
    }

    public synchronized boolean connected() { return port != null && port.isOpen(); }

    /** Envoie tx ; fixed > 0 : lit exactement fixed octets, sinon lit jusqu'à '#'. */
    synchronized String cmd(String tx, int fixed) throws IOException {
        if (!connected()) throw new IOException("Non connecté");
        port.flushIOBuffers();
        byte[] b = tx.getBytes();
        if (port.writeBytes(b, b.length) != b.length) throw new IOException("Écriture série");
        var out = new ByteArrayOutputStream();
        byte[] c = new byte[1];
        while (true) {
            if (port.readBytes(c, 1) != 1) throw new IOException("Timeout série (" + tx + ")");
            if (fixed <= 0 && c[0] == '#') return out.toString();
            out.write(c[0]);
            if (fixed > 0 && out.size() == fixed) return out.toString();
            if (out.size() > 64) throw new IOException("Réponse invalide");
        }
    }

    /** Commande à acquittement « 1 ». */
    void ack(String tx) throws IOException {
        String r = cmd(tx, 1);
        if (!r.equals("1")) throw new IOException("Refusé par la monture (" + tx + ")");
    }

    /** Commande sans réponse (flèches). */
    synchronized void fire(String tx) throws IOException {
        if (!connected()) throw new IOException("Non connecté");
        byte[] b = tx.getBytes();
        port.writeBytes(b, b.length);
    }

    // --- identification ---
    public String model() throws IOException {
        String code = cmd(":MountInfo#", 4);
        return MODELS.getOrDefault(code, code.matches("\\d{4}") ? "iOptron " + code : "");
    }

    public String firmware() throws IOException {
        String f = cmd(":FW1#", 0);
        return f.length() >= 6 ? "20" + f.substring(4, 6) + "-" + f.substring(2, 4) + "-" + f.substring(0, 2) : f;
    }

    /** :GLS# — met à jour lonDeg/latDeg/gps/sysStatus/trackRate/arrowRate/hemisphere. */
    public void status() throws IOException {
        String s = cmd(":GLS#", 0);
        lonDeg = Long.parseLong(s.substring(0, 9)) / 360000.0;
        latDeg = Long.parseLong(s.substring(9, 17)) / 360000.0 - 90.0;
        gps = s.charAt(17) - '0';
        sysStatus = s.charAt(18) - '0';
        trackRate = s.charAt(19) - '0';
        arrowRate = s.charAt(20) - '0';
        hemisphere = s.charAt(22) - '0';
    }

    public boolean parked() { return sysStatus == 6; }
    public boolean tracking() { return sysStatus == 1 || sysStatus == 5; }
    public boolean slewing() { return sysStatus == 2; }

    // --- position ---
    /** {raDeg, decDeg, pierSide} (JNow). */
    public double[] raDec() throws IOException {
        String s = cmd(":GEP#", 0);
        double dec = Long.parseLong(s.substring(0, 9)) / 360000.0;
        double ra = Long.parseLong(s.substring(9, 18)) / 360000.0;
        double pier = s.length() > 18 ? s.charAt(18) - '0' : 2;
        return new double[]{ra, dec, pier};
    }

    void target(double ra, double dec) throws IOException {
        ack(String.format(":SRA%09d#", Math.round(((ra % 360 + 360) % 360) * 360000)));
        ack(String.format(":Sd%+09d#", Math.round(dec * 360000)));
    }

    public void gotoRaDec(double ra, double dec) throws IOException {
        target(ra, dec);
        String r = cmd(":MS1#", 1);
        if (!r.equals("1")) throw new IOException("GOTO refusé (cible sous les limites ?)");
    }

    /** Sync : « tu n'es pas là, tu es là » — recale le pointage, sans toucher au suivi. */
    public void sync(double ra, double dec) throws IOException {
        target(ra, dec);
        ack(":CM#");
    }

    public void stopSlew() throws IOException { ack(":Q#"); }

    // --- suivi : rate 0 sidéral, 1 lunaire, 2 solaire, 3 king ---
    public void track(boolean on) throws IOException { ack(on ? ":ST1#" : ":ST0#"); }
    public void trackRate(int r) throws IOException { ack(":RT" + r + "#"); }

    // --- park / zéro ---
    public void park() throws IOException { String r = cmd(":MP1#", 1); if (!r.equals("1")) throw new IOException("Park refusé"); }
    public void unpark() throws IOException { cmd(":MP0#", 1); }
    public void gotoZero() throws IOException { ack(":MH#"); }

    // --- heure ---
    /** Heure de la monture : "JJ/MM/AAAA HH:MM:SS UTC±h.m (été)". */
    public String time() throws IOException {
        String s = cmd(":GUT#", 0);
        int tz = Integer.parseInt(s.substring(0, 4));
        boolean dst = s.charAt(4) == '1';
        long ms = Long.parseLong(s.substring(5, 18)) + J2000_MS;
        return Instant.ofEpochMilli(ms) + String.format("  TZ %+d min%s", tz, dst ? " (été)" : "");
    }

    /** Règle la monture à l'heure du PC (UTC + fuseau + heure d'été). */
    public void setTimeNow() throws IOException {
        var z = ZonedDateTime.now();
        var rules = z.getZone().getRules();
        int stdMin = rules.getStandardOffset(z.toInstant()).getTotalSeconds() / 60;
        ack(String.format(":SG%+04d#", stdMin));
        ack(":SDS" + (rules.isDaylightSavings(z.toInstant()) ? 1 : 0) + "#");
        ack(String.format(":SUT%013d#", System.currentTimeMillis() - J2000_MS));
    }

    // --- lieu ---
    public void setLocation(double lat, double lon) throws IOException {
        ack(String.format(":SLO%+09d#", Math.round(lon * 360000)));
        ack(String.format(":SLA%+09d#", Math.round(lat * 360000)));
        ack(":SHE" + (lat >= 0 ? 1 : 0) + "#");
    }

    // --- flèches (vitesse 1..9 = 1x à 1024x sidéral ; stop via stopNS/stopEW) ---
    public void arrowRate(int r) throws IOException { ack(":SR" + r + "#"); }
    public void moveN() throws IOException { fire(":mn#"); }
    public void moveS() throws IOException { fire(":ms#"); }
    public void moveE() throws IOException { fire(":me#"); }
    public void moveW() throws IOException { fire(":mw#"); }
    public void stopNS() throws IOException { ack(":qD#"); }
    public void stopEW() throws IOException { ack(":qR#"); }

    @Override public synchronized void close() { if (port != null) { port.closePort(); port = null; } }
}
