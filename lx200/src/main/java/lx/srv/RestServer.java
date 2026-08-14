package lx.srv;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import lx.proto.LX200;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.function.Consumer;

/**
 * API REST (contrat Star Selector) :
 *   GET  /api/position -> {"ra","dec","tracking","aligned","name"}
 *   POST /api/goto     <- {"ra","dec","name"}
 *   POST /api/sync     <- {"ra","dec","name"}
 */
public class RestServer {
    final LX200 lx;
    final Consumer<String> log;
    final ObjectMapper om = new ObjectMapper();
    HttpServer srv;
    volatile double[] cachedPos;
    volatile long cacheTs;
    volatile String name = "LX200";

    public RestServer(LX200 lx, Consumer<String> log) { this.lx = lx; this.log = log; }

    public void setName(String n) { name = n; }

    public void start(int port) throws IOException {
        stop();
        srv = HttpServer.create(new InetSocketAddress(port), 0);
        srv.createContext("/api/position", e -> handle(e, this::position));
        srv.createContext("/api/goto", e -> handle(e, x -> move(x, false)));
        srv.createContext("/api/sync", e -> handle(e, x -> move(x, true)));
        srv.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        srv.start();
    }

    public void stop() { if (srv != null) { srv.stop(0); srv = null; } }

    interface H { void run(HttpExchange e) throws Exception; }

    void handle(HttpExchange e, H h) throws IOException {
        try { h.run(e); }
        catch (Exception ex) { json(e, 503, Map.of("error", String.valueOf(ex.getMessage()))); }
        finally { e.close(); }
    }

    void position(HttpExchange e) throws Exception {
        if (!lx.connected()) { json(e, 503, Map.of("error", "monture non connectée")); return; }
        long now = System.currentTimeMillis();
        if (now - cacheTs > 500) {
            lx.readStatus();
            cachedPos = lx.raDec();
            cacheTs = now;
        }
        json(e, 200, Map.of("ra", cachedPos[0], "dec", cachedPos[1],
                "tracking", lx.gwTracking, "aligned", lx.gwAligned, "name", name));
    }

    void move(HttpExchange e, boolean sync) throws Exception {
        JsonNode n = om.readTree(e.getRequestBody());
        double ra = n.path("ra").asDouble(), dec = n.path("dec").asDouble();
        String obj = n.path("name").asText("");
        if (!lx.connected()) { json(e, 503, Map.of("error", "monture non connectée")); return; }
        lx.readStatus();
        if (!lx.gwAligned) { json(e, 409, Map.of("error", "monture non alignée")); return; }
        if (sync) lx.sync(ra, dec); else lx.gotoRaDec(ra, dec);
        cacheTs = 0;
        log.accept((sync ? "SYNC " : "GOTO ") + obj + String.format("  (RA %.4f°, Dec %.4f°)", ra, dec));
        json(e, 200, Map.of("ok", true));
    }

    void json(HttpExchange e, int code, Object body) throws IOException {
        byte[] b = om.writeValueAsBytes(body);
        e.getResponseHeaders().set("Content-Type", "application/json");
        e.sendResponseHeaders(code, b.length);
        e.getResponseBody().write(b);
    }
}
