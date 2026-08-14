package sky.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import sky.Target;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import static sky.astro.Astro.D2R;
import static sky.astro.Astro.R2D;

/** Chargement asynchrone des catalogues en ligne (cache local ~/.starselector). */
public class Catalogs {
    public static final Path DIR = Path.of(System.getProperty("user.home"), ".starselector");

    static final String HIP_URL = "https://tapvizier.cds.unistra.fr/TAPVizieR/tap/sync?REQUEST=doQuery&LANG=ADQL&FORMAT=csv&QUERY="
            + URLEncoder.encode("SELECT RAICRS,DEICRS,Vmag FROM \"I/239/hip_main\" WHERE Vmag IS NOT NULL", StandardCharsets.UTF_8);
    static final String NGC_URL = "https://raw.githubusercontent.com/mattiaverga/OpenNGC/master/database_files/NGC.csv";
    static final String ADD_URL = "https://raw.githubusercontent.com/mattiaverga/OpenNGC/master/database_files/addendum.csv";
    static final String LINES_URL = "https://raw.githubusercontent.com/ofrohn/d3-celestial/master/data/constellations.lines.json";

    public static class DSO {
        public String name, messier, key, mkey; // key = nom normalisé
        public List<String> common;
        public int type; // 0 galaxie 1 amas glob. 2 amas ouvert 3 nébuleuse 4 néb. planétaire 5 autre
        public double ra, dec; // rad
        public float mag, majAx; // majAx arcmin
    }

    public volatile float[] starRa = new float[0], starDec = new float[0], starMag = new float[0];
    public volatile int nStars = 0;
    public final List<DSO> dsos = new ArrayList<>();
    public final List<double[][]> constLines = new ArrayList<>();

    public static final String[] NAMED_N = {"Sirius", "Canopus", "Arcturus", "Vega", "Capella", "Rigel", "Procyon",
            "Achernar", "Bételgeuse", "Altaïr", "Aldébaran", "Antarès", "Spica", "Pollux", "Fomalhaut", "Deneb",
            "Régulus", "Polaris", "Castor", "Mizar"};
    public static final double[] NAMED_RA = {101.2875, 95.9879, 213.9153, 279.2347, 79.1723, 78.6345, 114.8255,
            24.4285, 88.7929, 297.6959, 68.9802, 247.3519, 201.2983, 116.3290, 344.4128, 310.3580,
            152.0930, 37.9546, 113.6495, 200.9814};
    public static final double[] NAMED_DE = {-16.7161, -52.6957, 19.1824, 38.7837, 45.9980, -8.2016, 5.2250,
            -57.2368, 7.4071, 8.8683, 16.5093, -26.4320, -11.1613, 28.0262, -29.6222, 45.2803,
            11.9672, 89.2641, 31.8883, 54.9254};
    public static final double[] NAMED_MG = {-1.46, -0.74, -0.05, 0.03, 0.08, 0.13, 0.34,
            0.46, 0.50, 0.76, 0.86, 1.06, 0.97, 1.14, 1.16, 1.25, 1.40, 1.98, 1.58, 2.23};

    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    public void loadAsync(Consumer<String> info, Runnable repaint) {
        Thread t = new Thread(() -> {
            try {
                info.accept("Chargement Hipparcos (VizieR)…");
                loadHip();
                info.accept(nStars + " étoiles Hipparcos chargées");
            } catch (Exception e) { info.accept("Hipparcos : " + e.getMessage()); }
            repaint.run();
            try {
                info.accept("Chargement OpenNGC (NGC/IC/Messier)…");
                loadNgc(NGC_URL, "ngc.csv");
                loadNgc(ADD_URL, "addendum.csv");
                info.accept(dsos.size() + " objets du ciel profond chargés");
            } catch (Exception e) { info.accept("OpenNGC : " + e.getMessage()); }
            repaint.run();
            try { loadLines(); } catch (Exception ignored) {}
            repaint.run();
            info.accept("Catalogues prêts");
        }, "catalogs");
        t.setDaemon(true); t.start();
    }

    String download(String url, String file) throws Exception {
        Files.createDirectories(DIR);
        Path f = DIR.resolve(file);
        if (Files.exists(f) && Files.size(f) > 1000) return Files.readString(f);
        var rq = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(3)).GET().build();
        String body = http.send(rq, HttpResponse.BodyHandlers.ofString()).body();
        Files.writeString(f, body);
        return body;
    }

    void loadHip() throws Exception {
        String csv = download(HIP_URL, "hip.csv");
        String[] lines = csv.split("\n");
        float[] ra = new float[lines.length], de = new float[lines.length], mg = new float[lines.length];
        int n = 0;
        for (String l : lines) {
            String[] c = l.split(",");
            if (c.length < 3) continue;
            try {
                float r = Float.parseFloat(c[0].trim()), d = Float.parseFloat(c[1].trim()), m = Float.parseFloat(c[2].trim());
                ra[n] = (float) (r * D2R); de[n] = (float) (d * D2R); mg[n] = m; n++;
            } catch (NumberFormatException ignored) {}
        }
        starRa = ra; starDec = de; starMag = mg; nStars = n;
    }

    void loadNgc(String url, String file) throws Exception {
        String csv = download(url, file);
        String[] lines = csv.split("\n");
        if (lines.length < 2) return;
        Map<String, Integer> h = new HashMap<>();
        String[] head = lines[0].split(";");
        for (int i = 0; i < head.length; i++) h.put(head[i].trim(), i);
        int iName = h.getOrDefault("Name", 0), iType = h.getOrDefault("Type", 1);
        int iRa = h.getOrDefault("RA", 2), iDec = h.getOrDefault("Dec", 3);
        int iMaj = h.getOrDefault("MajAx", 5), iB = h.getOrDefault("B-Mag", 8), iV = h.getOrDefault("V-Mag", 9);
        int iM = h.getOrDefault("M", 23), iCom = h.getOrDefault("Common names", 28);
        synchronized (dsos) {
            for (int li = 1; li < lines.length; li++) {
                String[] c = lines[li].split(";", -1);
                if (c.length <= Math.max(iDec, iType)) continue;
                String type = c[iType].trim();
                if (type.isEmpty() || type.equals("Dup") || type.equals("NonEx")) continue;
                double ra = parseRa(c[iRa]), dec = parseDec(c[iDec]);
                if (Double.isNaN(ra) || Double.isNaN(dec)) continue;
                DSO o = new DSO();
                o.name = pretty(c[iName].trim());
                o.ra = ra; o.dec = dec;
                o.type = typeOf(type);
                o.mag = pf(c, iV, pf(c, iB, 99));
                o.majAx = pf(c, iMaj, 0);
                String m = iM < c.length ? c[iM].trim() : "";
                if (!m.isEmpty()) { o.messier = "M" + Integer.parseInt(m); o.mkey = o.messier; }
                o.key = norm(o.name);
                String com = iCom < c.length ? c[iCom].trim() : "";
                if (!com.isEmpty()) {
                    o.common = new ArrayList<>();
                    for (String s : com.split(",")) o.common.add(norm(s));
                }
                dsos.add(o);
            }
        }
    }

    static float pf(String[] c, int i, float def) {
        if (i >= c.length || c[i].isBlank()) return def;
        try { return Float.parseFloat(c[i].trim()); } catch (Exception e) { return def; }
    }

    static double parseRa(String s) {
        try {
            String[] p = s.trim().split(":");
            return (Double.parseDouble(p[0]) + Double.parseDouble(p[1]) / 60 + Double.parseDouble(p[2]) / 3600) * 15 * D2R;
        } catch (Exception e) { return Double.NaN; }
    }

    static double parseDec(String s) {
        try {
            s = s.trim();
            int sg = s.startsWith("-") ? -1 : 1;
            String[] p = s.replace("+", "").replace("-", "").split(":");
            return sg * (Double.parseDouble(p[0]) + Double.parseDouble(p[1]) / 60 + Double.parseDouble(p[2]) / 3600) * D2R;
        } catch (Exception e) { return Double.NaN; }
    }

    static String pretty(String n) {
        return n.replaceFirst("^NGC0*", "NGC ").replaceFirst("^IC0*", "IC ");
    }

    static int typeOf(String t) {
        if (t.startsWith("G") && !t.startsWith("GCl")) return 0;
        if (t.equals("GCl")) return 1;
        if (t.equals("OCl")) return 2;
        if (t.equals("PN")) return 4;
        if (t.equals("Neb") || t.equals("HII") || t.equals("EmN") || t.equals("RfN")
                || t.equals("SNR") || t.equals("Cl+N") || t.equals("DrkN")) return 3;
        return 5;
    }

    void loadLines() throws Exception {
        String json = download(LINES_URL, "constellations.lines.json");
        JsonNode root = new ObjectMapper().readTree(json);
        synchronized (constLines) {
            for (JsonNode f : root.path("features"))
                for (JsonNode line : f.path("geometry").path("coordinates")) {
                    double[][] pts = new double[line.size()][2];
                    for (int i = 0; i < line.size(); i++) {
                        double lon = line.get(i).get(0).asDouble();
                        pts[i][0] = (lon < 0 ? lon + 360 : lon) * D2R;
                        pts[i][1] = line.get(i).get(1).asDouble() * D2R;
                    }
                    constLines.add(pts);
                }
        }
    }

    public static String norm(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace(" ", "").toUpperCase(Locale.ROOT);
    }

    public Target find(String q) {
        String n = norm(q);
        if (n.isEmpty()) return null;
        synchronized (dsos) {
            for (DSO o : dsos)
                if (n.equals(o.key) || n.equals(o.mkey) || (o.common != null && o.common.contains(n)))
                    return new Target(o.messier != null ? o.messier + " · " + o.name : o.name, o.ra * R2D, o.dec * R2D);
        }
        for (int i = 0; i < NAMED_N.length; i++)
            if (norm(NAMED_N[i]).equals(n)) return new Target(NAMED_N[i], NAMED_RA[i], NAMED_DE[i]);
        return null;
    }
}
