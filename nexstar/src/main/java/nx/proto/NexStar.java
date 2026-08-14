package nx.proto;

import com.fazecast.jSerialComm.SerialPort;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Map;

/**
 * Protocole Celestron NexStar (port PC de la raquette, 9600 8N1).
 * Commandes ASCII/binaires terminées par '#'. Coordonnées : fraction de tour sur 32 bits.
 */
public class NexStar implements AutoCloseable {
    static final Map<Integer, String> MODELS = Map.ofEntries(
            Map.entry(1, "GPS Series"), Map.entry(3, "i-Series"), Map.entry(4, "i-Series SE"),
            Map.entry(5, "CGE"), Map.entry(6, "Advanced GT"), Map.entry(7, "SLT"),
            Map.entry(9, "CPC"), Map.entry(10, "GT"), Map.entry(11, "NexStar 4/5 SE"),
            Map.entry(12, "NexStar 6/8 SE"), Map.entry(13, "CGE Pro"), Map.entry(14, "CGEM DX"),
            Map.entry(15, "LCM"), Map.entry(16, "Sky Prodigy"), Map.entry(17, "CPC Deluxe"),
            Map.entry(20, "AVX"), Map.entry(22, "Evolution"), Map.entry(23, "CGX"), Map.entry(24, "CGX-L"));

    SerialPort port;

    public static String[] ports() {
        return Arrays.stream(SerialPort.getCommPorts()).map(SerialPort::getSystemPortPath).toArray(String[]::new);
    }

    public synchronized void connect(String path) throws IOException {
        close();
        port = SerialPort.getCommPort(path);
        port.setComPortParameters(9600, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
        port.setComPortTimeouts(SerialPort.TIMEOUT_READ_BLOCKING, 3500, 3500);
        if (!port.openPort()) throw new IOException("Impossible d'ouvrir " + path);
        byte[] r = cmd(new byte[]{'K', 'x'});                      // echo test
        if (r.length != 1 || r[0] != 'x') throw new IOException("Pas de réponse NexStar sur " + path);
    }

    public synchronized boolean connected() { return port != null && port.isOpen(); }

    /** Envoie tx, lit jusqu'à '#'. Retourne la réponse sans le '#'. */
    synchronized byte[] cmd(byte[] tx) throws IOException {
        if (!connected()) throw new IOException("Non connecté");
        port.flushIOBuffers();
        if (port.writeBytes(tx, tx.length) != tx.length) throw new IOException("Écriture série");
        var out = new ByteArrayOutputStream();
        byte[] b = new byte[1];
        while (true) {
            if (port.readBytes(b, 1) != 1) throw new IOException("Timeout série");
            if (b[0] == '#') return out.toByteArray();
            out.write(b[0]);
            if (out.size() > 64) throw new IOException("Réponse invalide");
        }
    }

    // --- conversions : degrés <-> fraction de tour 32 bits en hexa ---
    static String hex(double deg) { return String.format("%08X", (long) (((deg % 360 + 360) % 360) / 360.0 * 4294967296.0) & 0xFFFFFFFFL); }
    static double deg(String h) { return Long.parseLong(h, 16) / 4294967296.0 * 360.0; }

    // --- état ---
    public String version() throws IOException { byte[] r = cmd(new byte[]{'V'}); return (r[0] & 0xFF) + "." + (r[1] & 0xFF); }
    public String model() throws IOException { int m = cmd(new byte[]{'m'})[0] & 0xFF; return MODELS.getOrDefault(m, "NexStar " + m); }
    public boolean aligned() throws IOException { return cmd(new byte[]{'J'})[0] != 0; }
    public boolean slewing() throws IOException { return cmd(new byte[]{'L'})[0] == '1'; }
    public void cancelGoto() throws IOException { cmd(new byte[]{'M'}); }

    /** {raDeg, decDeg} précis (J2000 si la raquette est en mode par défaut : JNow en pratique, voir README). */
    public double[] raDec() throws IOException {
        String[] p = new String(cmd(new byte[]{'e'})).split(",");
        double dec = deg(p[1]);
        if (dec > 180) dec -= 360;
        return new double[]{deg(p[0]), dec};
    }

    public void gotoRaDec(double ra, double dec) throws IOException { cmd(("r" + hex(ra) + "," + hex(dec)).getBytes()); }

    /** Sync : « tu n'es pas là, tu es là » — affine le pointage sans casser l'alignement. */
    public void sync(double ra, double dec) throws IOException { cmd(("s" + hex(ra) + "," + hex(dec)).getBytes()); }

    // --- suivi : 0 off, 1 alt-az, 2 EQ nord, 3 EQ sud ---
    public int tracking() throws IOException { return cmd(new byte[]{'t'})[0] & 0xFF; }
    public void tracking(int mode) throws IOException { cmd(new byte[]{'T', (byte) mode}); }

    // --- heure ---
    public String time() throws IOException {
        byte[] r = cmd(new byte[]{'h'});
        return String.format("%02d/%02d/20%02d %02d:%02d:%02d UTC%+d%s",
                r[4] & 0xFF, r[3] & 0xFF, r[5] & 0xFF, r[0] & 0xFF, r[1] & 0xFF, r[2] & 0xFF,
                (byte) r[6], (r[7] != 0 ? " (été)" : ""));
    }

    /** Règle le télescope à l'heure du PC (fuseau + heure d'été corrects). */
    public void setTimeNow() throws IOException {
        var z = ZonedDateTime.now();
        var rules = z.getZone().getRules();
        int std = rules.getStandardOffset(z.toInstant()).getTotalSeconds() / 3600;
        boolean dst = rules.isDaylightSavings(z.toInstant());
        cmd(new byte[]{'H', (byte) z.getHour(), (byte) z.getMinute(), (byte) z.getSecond(),
                (byte) z.getMonthValue(), (byte) z.getDayOfMonth(), (byte) (z.getYear() - 2000),
                (byte) std, (byte) (dst ? 1 : 0)});
    }

    // --- lieu ---
    /** {latDeg, lonDeg} signés. */
    public double[] location() throws IOException {
        byte[] r = cmd(new byte[]{'w'});
        double lat = (r[0] & 0xFF) + (r[1] & 0xFF) / 60.0 + (r[2] & 0xFF) / 3600.0;
        double lon = (r[4] & 0xFF) + (r[5] & 0xFF) / 60.0 + (r[6] & 0xFF) / 3600.0;
        return new double[]{r[3] == 0 ? lat : -lat, r[7] == 0 ? lon : -lon};
    }

    public void setLocation(double lat, double lon) throws IOException {
        cmd(new byte[]{'W', (byte) (int) Math.abs(lat), (byte) ((int) (Math.abs(lat) * 60) % 60),
                (byte) ((int) (Math.abs(lat) * 3600) % 60), (byte) (lat >= 0 ? 0 : 1),
                (byte) (int) Math.abs(lon), (byte) ((int) (Math.abs(lon) * 60) % 60),
                (byte) ((int) (Math.abs(lon) * 3600) % 60), (byte) (lon >= 0 ? 0 : 1)});
    }

    // --- déplacement manuel à vitesse fixe (rate -9..9, 0 = stop) ---
    public void slewRa(int rate) throws IOException { slew(16, rate); }
    public void slewDec(int rate) throws IOException { slew(17, rate); }

    void slew(int axis, int rate) throws IOException {
        cmd(new byte[]{'P', 2, (byte) axis, (byte) (rate >= 0 ? 36 : 37), (byte) Math.abs(rate), 0, 0, 0});
    }

    @Override public synchronized void close() { if (port != null) { port.closePort(); port = null; } }
}
