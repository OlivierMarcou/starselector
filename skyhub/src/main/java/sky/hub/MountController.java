package sky.hub;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * Relais vers le pilote de monture actif (contrat Star Selector inchangé) :
 *   GET  /api/position   POST /api/goto   POST /api/sync
 * Config à chaud : GET/PUT /api/config {"mount_url": "..."}
 * Statut : GET /api/status
 */
@RestController
@RequestMapping("/api")
public class MountController {
    final RestClient http = RestClient.builder().build();
    final PreviewStore store;
    volatile String mountUrl;

    public MountController(@Value("${mount.url}") String mountUrl, PreviewStore store) {
        this.mountUrl = mountUrl;
        this.store = store;
    }

    @GetMapping("/position")
    public ResponseEntity<String> position() { return forwardGet("/position"); }

    @PostMapping("/goto")
    public ResponseEntity<String> goTo(@RequestBody String body) {
        store.rememberTarget(body, "goto");
        return forwardPost("/goto", body);
    }

    @PostMapping("/sync")
    public ResponseEntity<String> sync(@RequestBody String body) {
        store.rememberTarget(body, "sync");
        return forwardPost("/sync", body);
    }

    ResponseEntity<String> forwardGet(String path) {
        try {
            return http.get().uri(mountUrl + path)
                    .exchange((rq, rs) -> ResponseEntity.status(rs.getStatusCode())
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(new String(rs.getBody().readAllBytes())));
        } catch (Exception e) { return unreachable(e); }
    }

    ResponseEntity<String> forwardPost(String path, String body) {
        try {
            return http.post().uri(mountUrl + path)
                    .contentType(MediaType.APPLICATION_JSON).body(body)
                    .exchange((rq, rs) -> ResponseEntity.status(rs.getStatusCode())
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(new String(rs.getBody().readAllBytes())));
        } catch (Exception e) { return unreachable(e); }
    }

    ResponseEntity<String> unreachable(Exception e) {
        return ResponseEntity.status(503).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"pilote de monture injoignable (" + mountUrl + ")\"}");
    }

    @GetMapping("/config")
    public Map<String, String> config() { return Map.of("mount_url", mountUrl); }

    @PutMapping("/config")
    public Map<String, String> setConfig(@RequestBody JsonNode n) {
        String u = n.path("mount_url").asText("");
        if (!u.isBlank()) mountUrl = u.replaceAll("/+$", "");
        return config();
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        boolean ok;
        try { ok = http.get().uri(mountUrl + "/position").exchange((rq, rs) -> rs.getStatusCode().is2xxSuccessful()); }
        catch (Exception e) { ok = false; }
        return Map.of("mount_url", mountUrl, "mount_ok", ok, "previews", store.count());
    }
}
