package sky.net;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Client du service web REST/JSON télescope.
 * GET  {base}/position  -> {"ra": deg, "dec": deg, "tracking": bool, "name": "..."}
 * POST {base}/goto      <- {"ra": deg, "dec": deg, "name": "..."}
 */
public class TelescopeClient {
    public volatile String base = "http://localhost:8080/api";
    public volatile double[] pos;          // {raDeg, decDeg} ou null
    public volatile boolean connected;
    public volatile String targetName = "";

    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    final ObjectMapper om = new ObjectMapper();
    final ScheduledExecutorService ex = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "telescope"); t.setDaemon(true); return t;
    });

    public void start(Consumer<TelescopeClient> listener) {
        ex.scheduleWithFixedDelay(() -> {
            try {
                var rq = HttpRequest.newBuilder(URI.create(base + "/position"))
                        .timeout(Duration.ofSeconds(3)).GET().build();
                var rs = http.send(rq, HttpResponse.BodyHandlers.ofString());
                if (rs.statusCode() == 200) {
                    JsonNode n = om.readTree(rs.body());
                    pos = new double[]{n.path("ra").asDouble(), n.path("dec").asDouble()};
                    targetName = n.path("name").asText("");
                    connected = true;
                } else { connected = false; pos = null; }
            } catch (Exception e) { connected = false; pos = null; }
            listener.accept(this);
        }, 0, 2, TimeUnit.SECONDS);
    }

    public void gotoTarget(double raDeg, double decDeg, String name, Consumer<Boolean> result) {
        post("/goto", raDeg, decDeg, name, result);
    }

    /** Sync : indique à la monture sa vraie position sans casser l'alignement. */
    public void syncTarget(double raDeg, double decDeg, String name, Consumer<Boolean> result) {
        post("/sync", raDeg, decDeg, name, result);
    }

    void post(String path, double raDeg, double decDeg, String name, Consumer<Boolean> result) {
        ex.execute(() -> {
            try {
                String json = om.writeValueAsString(Map.of("ra", raDeg, "dec", decDeg, "name", name));
                var rq = HttpRequest.newBuilder(URI.create(base + path))
                        .header("Content-Type", "application/json")
                        .timeout(Duration.ofSeconds(5))
                        .POST(HttpRequest.BodyPublishers.ofString(json)).build();
                int sc = http.send(rq, HttpResponse.BodyHandlers.ofString()).statusCode();
                result.accept(sc >= 200 && sc < 300);
            } catch (Exception e) { result.accept(false); }
        });
    }
}
