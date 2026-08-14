package demo.mount;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.function.Consumer;

/** Sert le même contrat que les vrais pilotes : GET /api/position, POST /api/goto, POST /api/sync. */
public class MountServer {
    final FakeMount m;
    final Consumer<String> log;
    final ObjectMapper om = new ObjectMapper();
    HttpServer srv;

    public MountServer(FakeMount m, Consumer<String> log) { this.m = m; this.log = log; }

    public void start(int port) throws IOException {
        stop();
        srv = HttpServer.create(new InetSocketAddress(port), 0);
        srv.createContext("/api/position", e -> handle(e, this::position));
        srv.createContext("/api/goto", e -> handle(e, x -> move(x, false)));
        srv.createContext("/api/sync", e -> handle(e, x -> move(x, true)));
        srv.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        srv.start();
        // animation de la monture
        Thread.ofVirtual().start(() -> {
            while (srv != null) { m.step(); try { Thread.sleep(50); } catch (InterruptedException e) { return; } }
        });
    }

    public void stop() { if (srv != null) { srv.stop(0); srv = null; } }
    public boolean running() { return srv != null; }

    interface H { void run(HttpExchange e) throws Exception; }

    void handle(HttpExchange e, H h) throws IOException {
        try { h.run(e); } catch (Exception ex) { json(e, 500, Map.of("error", String.valueOf(ex.getMessage()))); }
        finally { e.close(); }
    }

    void position(HttpExchange e) throws Exception {
        json(e, 200, Map.of("ra", m.ra, "dec", m.dec, "tracking", m.tracking,
                "aligned", m.aligned, "slewing", m.slewing, "name", m.name));
    }

    void move(HttpExchange e, boolean sync) throws Exception {
        JsonNode n = om.readTree(e.getRequestBody());
        double ra = n.path("ra").asDouble(), dec = n.path("dec").asDouble();
        String obj = n.path("name").asText("");
        if (sync) m.sync(ra, dec); else m.goTo(ra, dec);
        log.accept((sync ? "SYNC " : "GOTO ") + obj + String.format("  (RA %.3f°, Dec %.3f°)", ra, dec));
        json(e, 200, Map.of("ok", true));
    }

    void json(HttpExchange e, int code, Object body) throws IOException {
        byte[] b = om.writeValueAsBytes(body);
        e.getResponseHeaders().set("Content-Type", "application/json");
        e.sendResponseHeaders(code, b.length);
        e.getResponseBody().write(b);
    }
}
