package sky.catalog;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static sky.astro.Astro.D2R;

/** Étoiles faibles (G <= 16) : cônes Gaia DR3 (TAP ESAC) chargés à la demande selon le champ. */
public class GaiaTiles {
    final LinkedHashMap<String, float[]> tiles = new LinkedHashMap<>(16, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String, float[]> e) { return size() > 10; }
    };
    volatile String fetching;
    public volatile boolean busy;
    final ExecutorService ex = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "gaia"); t.setDaemon(true); return t;
    });
    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    public synchronized List<float[]> view() { return new ArrayList<>(tiles.values()); }

    public void ensure(double raDeg, double decDeg, double radDeg, double maglim, Runnable cb) {
        double cell = Math.max(0.5, radDeg);
        double kr = Math.round(raDeg / cell) * cell, kd = Math.round(decDeg / cell) * cell;
        double rad = Math.min(5, radDeg * 1.5);
        String key = String.format(Locale.US, "%.2f_%.2f_%.1f_%.0f", kr, kd, rad, maglim);
        synchronized (this) {
            if (tiles.containsKey(key) || key.equals(fetching)) return;
            fetching = key;
        }
        busy = true;
        ex.execute(() -> {
            try {
                String adql = "SELECT TOP 25000 ra,dec,phot_g_mean_mag FROM gaiadr3.gaia_source"
                        + " WHERE phot_g_mean_mag<=" + String.format(Locale.US, "%.1f", maglim)
                        + " AND 1=CONTAINS(POINT('ICRS',ra,dec),CIRCLE('ICRS',"
                        + String.format(Locale.US, "%.4f,%.4f,%.3f", kr, kd, rad) + "))";
                var rq = HttpRequest.newBuilder(URI.create("https://gea.esac.esa.int/tap-server/tap/sync"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .timeout(Duration.ofSeconds(90))
                        .POST(HttpRequest.BodyPublishers.ofString(
                                "REQUEST=doQuery&LANG=ADQL&FORMAT=csv&QUERY=" + URLEncoder.encode(adql, StandardCharsets.UTF_8)))
                        .build();
                String csv = http.send(rq, HttpResponse.BodyHandlers.ofString()).body();
                String[] lines = csv.split("\n");
                float[] arr = new float[(lines.length - 1) * 3];
                int n = 0;
                for (int i = 1; i < lines.length; i++) {
                    String[] c = lines[i].split(",");
                    if (c.length < 3) continue;
                    try {
                        arr[n] = (float) (Double.parseDouble(c[0]) * D2R);
                        arr[n + 1] = (float) (Double.parseDouble(c[1]) * D2R);
                        arr[n + 2] = Float.parseFloat(c[2].trim());
                        n += 3;
                    } catch (NumberFormatException ignored) {}
                }
                float[] fin = java.util.Arrays.copyOf(arr, n);
                synchronized (this) { tiles.put(key, fin); }
            } catch (Exception ignored) {
            } finally {
                fetching = null; busy = false; cb.run();
            }
        });
    }
}
