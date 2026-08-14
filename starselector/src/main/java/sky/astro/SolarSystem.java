package sky.astro;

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
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static sky.astro.Astro.*;

/** Planètes (éléments Standish J2000 + dérives), Lune, Soleil, petits corps (JPL SBDB, cache local). */
public class SolarSystem {

    public static class Body {
        public final String name, type; // sun moon planet asteroid comet
        public final double raDeg, decDeg, mag;
        public final float[] rgb;
        Body(String n, String t, double[] eq, double mag, float[] c) {
            name = n; type = t; raDeg = eq[0] * R2D; decDeg = eq[1] * R2D; this.mag = mag; rgb = c;
        }
    }

    static final String[] PN = {"Mercure", "Vénus", "Terre", "Mars", "Jupiter", "Saturne", "Uranus", "Neptune"};
    // a, e, I, L, varpi, Omega (UA, deg) + dérives /siècle (Standish 1800-2050)
    static final double[][] EL = {
        {0.38709927, 0.20563593, 7.00497902, 252.25032350, 77.45779628, 48.33076593},
        {0.72333566, 0.00677672, 3.39467605, 181.97909950, 131.60246718, 76.67984255},
        {1.00000261, 0.01671123, -0.00001531, 100.46457166, 102.93768193, 0.0},
        {1.52371034, 0.09339410, 1.84969142, -4.55343205, -23.94362959, 49.55953891},
        {5.20288700, 0.04838624, 1.30439695, 34.39644051, 14.72847983, 100.47390909},
        {9.53667594, 0.05386179, 2.48599187, 49.95424423, 92.59887831, 113.66242448},
        {19.18916464, 0.04725744, 0.77263783, 313.23810451, 170.95427630, 74.01692503},
        {30.06992276, 0.00859048, 1.77004347, -55.12002969, 44.96476227, 131.78422574}};
    static final double[][] RT = {
        {0.00000037, 0.00001906, -0.00594749, 149472.67411175, 0.16047689, -0.12534081},
        {0.00000390, -0.00004107, -0.00078890, 58517.81538729, 0.00268329, -0.27769418},
        {0.00000562, -0.00004392, -0.01294668, 35999.37244981, 0.32327364, 0.0},
        {0.00001847, 0.00007882, -0.00813131, 19140.30268499, 0.44441088, -0.29257343},
        {-0.00011607, -0.00013253, -0.00183714, 3034.74612775, 0.21252668, 0.20469106},
        {-0.00125060, -0.00050991, 0.00193609, 1222.49362201, -0.41897216, -0.28867794},
        {-0.00196176, -0.00004397, -0.00242939, 428.48202785, 0.40805281, 0.04240589},
        {0.00026291, 0.00005105, 0.00035372, 218.45945325, -0.32241464, -0.00508664}};
    static final double[] PM = {-0.36, -4.34, 0, -1.51, -9.25, -8.88, -7.19, -6.87};
    static final float[][] PC = {
        {.8f, .8f, .8f}, {1f, .95f, .8f}, {0, 0, 0}, {1f, .45f, .3f},
        {1f, .85f, .6f}, {1f, .92f, .65f}, {.6f, .95f, 1f}, {.4f, .6f, 1f}};

    static class El { String name, type; double epoch, a, e, i, om, w, ma, h, k; }

    static final String[] ASTEROIDS = {"Ceres", "Pallas", "Juno", "Vesta", "Hygiea", "Eros"};
    static final String[] COMETS = {"1P", "2P", "12P", "67P", "103P"};

    final List<El> small = new ArrayList<>();
    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    final ObjectMapper om = new ObjectMapper();
    volatile List<Body> cache; volatile double cacheJd;

    public SolarSystem(Path cacheDir, Runnable onUpdate) {
        Thread t = new Thread(() -> {
            for (String n : ASTEROIDS) fetchSmall(cacheDir, n, "asteroid");
            for (String n : COMETS) fetchSmall(cacheDir, n, "comet");
            cacheJd = 0; onUpdate.run();
        }, "sbdb");
        t.setDaemon(true); t.start();
    }

    void fetchSmall(Path dir, String name, String type) {
        try {
            Path f = dir.resolve("sbdb_" + name.replace("/", "_") + ".json");
            String json;
            if (Files.exists(f)) json = Files.readString(f);
            else {
                var rq = HttpRequest.newBuilder(URI.create("https://ssd-api.jpl.nasa.gov/sbdb.api?sstr="
                        + URLEncoder.encode(name, StandardCharsets.UTF_8) + "&phys-par=1"))
                        .timeout(Duration.ofSeconds(20)).GET().build();
                json = http.send(rq, HttpResponse.BodyHandlers.ofString()).body();
                Files.createDirectories(dir); Files.writeString(f, json);
            }
            JsonNode root = om.readTree(json), orb = root.get("orbit");
            if (orb == null) return;
            El e = new El();
            e.name = root.path("object").path("fullname").asText(name).trim();
            e.type = type;
            e.epoch = orb.path("epoch").asDouble();
            double q = 0, tp = 0;
            for (JsonNode n : orb.path("elements")) {
                double v = n.path("value").asDouble();
                switch (n.path("name").asText()) {
                    case "a" -> e.a = v; case "e" -> e.e = v; case "i" -> e.i = v;
                    case "om" -> e.om = v; case "w" -> e.w = v; case "ma" -> e.ma = v;
                    case "q" -> q = v; case "tp" -> tp = v;
                }
            }
            if (e.a == 0 && q > 0 && e.e < 1) e.a = q / (1 - e.e);
            if (e.a <= 0 || e.e >= 1) return;
            if (e.ma == 0 && tp > 0) e.ma = R2D * (0.01720209895 / Math.pow(e.a, 1.5)) * (e.epoch - tp);
            e.h = type.equals("comet") ? 9 : 8; e.k = 6;
            for (JsonNode n : root.path("phys_par")) {
                String pn = n.path("name").asText();
                if (pn.equals("H") || pn.equals("M1")) e.h = n.path("value").asDouble(e.h);
                if (pn.equals("K1")) e.k = n.path("value").asDouble(e.k);
            }
            synchronized (small) { small.add(e); }
        } catch (Exception ignored) {}
    }

    static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    static double len(double[] v) { return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); }

    static double[] helioPlanet(int i, double T) {
        double a = EL[i][0] + RT[i][0] * T, e = EL[i][1] + RT[i][1] * T;
        double I = (EL[i][2] + RT[i][2] * T) * D2R, L = (EL[i][3] + RT[i][3] * T) * D2R;
        double vp = (EL[i][4] + RT[i][4] * T) * D2R, Om = (EL[i][5] + RT[i][5] * T) * D2R;
        return helioKepler(a, e, I, Om, vp - Om, L - vp);
    }

    public synchronized List<Body> bodies() {
        double jd = jdNow();
        if (cache != null && Math.abs(jd - cacheJd) < 2e-4) return cache;
        double T = (jd - 2451545.0) / 36525.0;
        double[] earth = helioPlanet(2, T);
        List<Body> out = new ArrayList<>();
        out.add(new Body("Soleil", "sun", eqFromEcl(-earth[0], -earth[1], -earth[2]), -26.7, new float[]{1f, .95f, .35f}));
        // Lune (basse précision, suffisant pour une carte)
        double d = jd - 2451545.0;
        double Lm = (218.316 + 13.176396 * d) * D2R, Mm = (134.963 + 13.064993 * d) * D2R, F = (93.272 + 13.229350 * d) * D2R;
        double lon = Lm + 6.289 * D2R * Math.sin(Mm), lat = 5.128 * D2R * Math.sin(F);
        out.add(new Body("Lune", "moon",
                eqFromEcl(Math.cos(lat) * Math.cos(lon), Math.cos(lat) * Math.sin(lon), Math.sin(lat)),
                -12.5, new float[]{.85f, .85f, .82f}));
        for (int i = 0; i < 8; i++) {
            if (i == 2) continue;
            double[] p = helioPlanet(i, T), g = sub(p, earth);
            out.add(new Body(PN[i], "planet", eqFromEcl(g[0], g[1], g[2]),
                    PM[i] + 5 * Math.log10(Math.max(1e-6, len(p) * len(g))), PC[i]));
        }
        synchronized (small) {
            for (El e : small) {
                double n = 0.01720209895 / Math.pow(e.a, 1.5);
                double M = e.ma * D2R + n * (jd - e.epoch);
                double[] p = helioKepler(e.a, e.e, e.i * D2R, e.om * D2R, e.w * D2R, M), g = sub(p, earth);
                double r = len(p), dl = len(g);
                double mag = e.type.equals("comet")
                        ? e.h + 5 * Math.log10(dl) + 2.5 * e.k * Math.log10(Math.max(0.1, r))
                        : e.h + 5 * Math.log10(Math.max(1e-6, r * dl));
                out.add(new Body(e.name, e.type, eqFromEcl(g[0], g[1], g[2]), mag,
                        e.type.equals("comet") ? new float[]{.5f, 1f, .9f} : new float[]{.75f, .7f, .6f}));
            }
        }
        cache = out; cacheJd = jd;
        return out;
    }

    static String norm(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replace(" ", "").toUpperCase(Locale.ROOT);
    }

    public Target find(String q) {
        String n = norm(q);
        for (Body b : bodies())
            if (norm(b.name).contains(n)) return new Target(b.name, b.raDeg, b.decDeg);
        return null;
    }
}
