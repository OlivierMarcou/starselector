package lx.proto;

import com.fazecast.jSerialComm.SerialPort;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Protocole Meade LX200 (classique, LX200GPS/ACF, Autostar). 9600 8N1, commandes ":xxx#".
 * Coordonnées en sexagésimal texte ; longitude comptée positive vers l'OUEST (0-360).
 */
public class LX200 implements AutoCloseable {
    static final Pattern SEX = Pattern.compile("(-?)(\\d+)\\D+(\\d+)(?:\\D+(\\d+(?:\\.\\d+)?))?");

    SerialPort port;
    /** Mode monture lu par ACK : 'A' alt-az, 'P' polaire/allemand, 'L' terrestre. */
    public volatile char mountMode = '?';
    /** :GW# supporté (Autostar) ? null = pas encore testé. */
    public volatile Boolean hasGW;
    public volatile boolean gwTracking = true, gwAligned = true;

    public static String[] ports() {
        return Arrays.stream(SerialPort.getCommPorts()).map(SerialPort::getSystemPortPath).toArray(String[]::new);
    }

    public synchronized void connect(String path, int baud) throws IOException {
        close();
        port = SerialPort.getCommPort(path);
        port.setComPortParameters(baud, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
        port.setComPortTimeouts(SerialPort.TIMEOUT_READ_BLOCKING, 2500, 2500);
        if (!port.openPort()) throw new IOException("Impossible d'ouvrir " + path);
        mountMode = ack();
        // bascule en haute précision si nécessaire (HH:MM.T -> HH:MM:SS)
        if (!rawRa().matches(".*:\\d+:\\d+.*")) fire(":U#");
    }

    public synchronized boolean connected() { return port != null && port.isOpen(); }

    // --- couche série ---
    synchronized void write(String tx) throws IOException {
        if (!connected()) throw new IOException("Non connecté");
        byte[] b = tx.getBytes();
        if (port.writeBytes(b, b.length) != b.length) throw new IOException("Écriture série");
    }

    /** Commande sans réponse. */
    public synchronized void fire(String tx) throws IOException { write(tx); }

    synchronized String untilHash(String tx) throws IOException {
        port.flushIOBuffers();
        write(tx);
        return readHash();
    }

    synchronized String readHash() throws IOException {
        var out = new ByteArrayOutputStream();
        byte[] c = new byte[1];
        while (true) {
            if (port.readBytes(c, 1) != 1) throw new IOException("Timeout série");
            if (c[0] == '#') return out.toString();
            out.write(c[0]);
            if (out.size() > 64) throw new IOException("Réponse invalide");
        }
    }

    synchronized char oneChar(String tx) throws IOException {
        port.flushIOBuffers();
        write(tx);
        byte[] c = new byte[1];
        if (port.readBytes(c, 1) != 1) throw new IOException("Timeout série");
        return (char) c[0];
    }

    /** ACK 0x06 : test de connexion + mode de monture. */
    synchronized char ack() throws IOException {
        port.flushIOBuffers();
        if (port.writeBytes(new byte[]{6}, 1) != 1) throw new IOException("Écriture série");
        byte[] c = new byte[1];
        if (port.readBytes(c, 1) != 1) throw new IOException("Pas de réponse LX200 (ACK)");
        return (char) c[0];
    }

    // --- parsing sexagésimal ---
    static double sex(String s) {
        Matcher m = SEX.matcher(s);
        if (!m.find()) throw new RuntimeException("Format inattendu : " + s);
        double v = Integer.parseInt(m.group(2)) + Integer.parseInt(m.group(3)) / 60.0
                + (m.group(4) != null ? Double.parseDouble(m.group(4)) / 3600.0 : 0);
        return m.group(1).isEmpty() ? v : -v;
    }

    String rawRa() throws IOException { return untilHash(":GR#"); }

    /** {raDeg, decDeg} (JNow). */
    public double[] raDec() throws IOException {
        double ra = sex(rawRa()) * 15.0;
        double dec = sex(untilHash(":GD#"));
        return new double[]{ra, dec};
    }

    // --- cible / GOTO / SYNC ---
    void target(double ra, double dec) throws IOException {
        double h = ((ra % 360) + 360) % 360 / 15;
        int hh = (int) h, hm = (int) ((h - hh) * 60), hs = (int) Math.round(((h - hh) * 60 - hm) * 60);
        if (hs == 60) { hs = 0; hm++; } if (hm == 60) { hm = 0; hh = (hh + 1) % 24; }
        if (oneChar(String.format(":Sr%02d:%02d:%02d#", hh, hm, hs)) != '1') throw new IOException("RA cible refusée");
        char sg = dec < 0 ? '-' : '+'; double ad = Math.abs(dec);
        int dd = (int) ad, dm = (int) ((ad - dd) * 60), ds = (int) Math.round(((ad - dd) * 60 - dm) * 60);
        if (ds == 60) { ds = 0; dm++; } if (dm == 60) { dm = 0; dd++; }
        if (oneChar(String.format(":Sd%c%02d*%02d:%02d#", sg, dd, dm, ds)) != '1') throw new IOException("Dec cible refusée");
    }

    public synchronized void gotoRaDec(double ra, double dec) throws IOException {
        target(ra, dec);
        char r = oneChar(":MS#");
        if (r != '0') throw new IOException("GOTO refusé : " + readHash());   // '1'/'2' + message + '#'
    }

    /** Sync : « tu n'es pas là, tu es là » — recale le pointage sans casser l'alignement. */
    public synchronized void sync(double ra, double dec) throws IOException {
        target(ra, dec);
        untilHash(":CM#");                                  // renvoie un message terminé par '#'
    }

    public void stop() throws IOException { fire(":Q#"); }

    /** :D# — barre de progression non vide pendant un GOTO. */
    public boolean slewing() throws IOException { return !untilHash(":D#").isBlank(); }

    /** :GW# (Autostar) — met à jour gwTracking / gwAligned. */
    public void readStatus() {
        if (Boolean.FALSE.equals(hasGW)) return;
        try {
            String s = untilHash(":GW#");
            if (s.length() >= 3) {
                mountMode = s.charAt(0);
                gwTracking = s.charAt(1) == 'T';
                gwAligned = s.charAt(2) != '0';
                hasGW = true;
            }
        } catch (Exception e) { hasGW = false; }            // LX200 classique : non supporté
    }

    // --- suivi ---
    public void trackSidereal() throws IOException { fire(":TQ#"); restoreMode(); }
    public void trackLunar() throws IOException { fire(":TL#"); restoreMode(); }
    /** Arrêt du suivi = mode terrestre (Autostar). */
    public void trackOff() throws IOException { fire(":AL#"); }
    void restoreMode() throws IOException {
        if (mountMode == 'A') fire(":AA#");
        else if (mountMode == 'P' || mountMode == 'G') fire(":AP#");
    }

    // --- vitesses du pad : G guide, C centrage, M recherche, S max ---
    public void rate(char r) throws IOException { fire(":R" + r + "#"); }
    public void moveN() throws IOException { fire(":Mn#"); }
    public void moveS() throws IOException { fire(":Ms#"); }
    public void moveE() throws IOException { fire(":Me#"); }
    public void moveW() throws IOException { fire(":Mw#"); }
    public void stopN() throws IOException { fire(":Qn#"); }
    public void stopS() throws IOException { fire(":Qs#"); }
    public void stopE() throws IOException { fire(":Qe#"); }
    public void stopW() throws IOException { fire(":Qw#"); }

    // --- identification ---
    public String product() {
        try { return untilHash(":GVP#") + " v" + untilHash(":GVN#"); }
        catch (Exception e) { return "LX200"; }              // classique : GVP non supporté
    }

    // --- heure ---
    public String time() throws IOException {
        return untilHash(":GC#") + " " + untilHash(":GL#") + " (UTC offset " + untilHash(":GG#") + "h)";
    }

    /** Règle date/heure/offset à l'heure du PC. Offset LX200 = heures à AJOUTER au local pour obtenir l'UTC. */
    public synchronized void setTimeNow() throws IOException {
        var z = ZonedDateTime.now();
        double off = -z.getOffset().getTotalSeconds() / 3600.0;
        if (oneChar(String.format(":SG%+05.1f#", off)) != '1') throw new IOException("Offset refusé");
        if (oneChar(String.format(":SL%02d:%02d:%02d#", z.getHour(), z.getMinute(), z.getSecond())) != '1')
            throw new IOException("Heure refusée");
        char r = oneChar(String.format(":SC%02d/%02d/%02d#", z.getMonthValue(), z.getDayOfMonth(), z.getYear() % 100));
        if (r != '1') throw new IOException("Date refusée");
        try {                                                // Autostar envoie "Updating Planetary Data#" + "#"
            port.setComPortTimeouts(SerialPort.TIMEOUT_READ_BLOCKING, 800, 800);
            readHash(); readHash();
        } catch (Exception ignore) {
        } finally { port.setComPortTimeouts(SerialPort.TIMEOUT_READ_BLOCKING, 2500, 2500); }
    }

    // --- lieu ---
    /** {latDeg, lonDeg est-positif}. */
    public double[] location() throws IOException {
        double lat = sex(untilHash(":Gt#"));
        double lonW = sex(untilHash(":Gg#"));               // ouest positif 0-360
        double lonE = -lonW;
        if (lonE < -180) lonE += 360;
        return new double[]{lat, lonE};
    }

    public synchronized void setLocation(double lat, double lonE) throws IOException {
        char sg = lat < 0 ? '-' : '+'; double al = Math.abs(lat);
        if (oneChar(String.format(":St%c%02d*%02d#", sg, (int) al, (int) Math.round((al - (int) al) * 60))) != '1')
            throw new IOException("Latitude refusée");
        double lonW = ((-lonE) % 360 + 360) % 360;
        if (oneChar(String.format(":Sg%03d*%02d#", (int) lonW, (int) Math.round((lonW - (int) lonW) * 60))) != '1')
            throw new IOException("Longitude refusée");
    }

    @Override public synchronized void close() { if (port != null) { port.closePort(); port = null; } }
}
