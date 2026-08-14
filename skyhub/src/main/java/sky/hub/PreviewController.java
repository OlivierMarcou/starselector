package sky.hub;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Previews envoyés par ASI Capture :
 *   POST   /api/preview               <- {"name","camera","date","exposure_us","gain","offset","width","height","format","data":base64}
 *   GET    /api/previews?limit=50     -> métadonnées (sans image), plus récent d'abord
 *   GET    /api/previews/{name}       -> métadonnées d'un preview
 *   GET    /api/previews/{name}/image -> image JPEG
 *   DELETE /api/previews/{name}
 * {name} avec ou sans l'extension .fits d'origine.
 */
@RestController
@RequestMapping("/api")
public class PreviewController {
    final PreviewStore store;

    public PreviewController(PreviewStore store) { this.store = store; }

    @PostMapping("/preview")
    public ResponseEntity<?> post(@RequestBody JsonNode body) {
        try {
            store.save(body);
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @GetMapping("/previews")
    public List<JsonNode> list(@RequestParam(defaultValue = "50") int limit) throws Exception {
        return store.list(Math.clamp(limit, 1, 500));
    }

    /** Dernier preview de chaque caméra (jusqu'à 6 par défaut), pour le tableau de bord multi-caméras. */
    @GetMapping("/cameras")
    public List<JsonNode> cameras(@RequestParam(defaultValue = "6") int limit) throws Exception {
        return store.cameras(Math.clamp(limit, 1, 12));
    }

    @GetMapping("/previews/{name}")
    public ResponseEntity<?> meta(@PathVariable String name) throws Exception {
        JsonNode n = store.meta(strip(name));
        return n == null ? notFound() : ResponseEntity.ok(n);
    }

    @GetMapping(value = "/previews/{name}/image", produces = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<?> image(@PathVariable String name) throws Exception {
        byte[] b = store.image(strip(name));
        return b == null ? notFound() : ResponseEntity.ok(b);
    }

    @DeleteMapping("/previews/{name}")
    public ResponseEntity<?> delete(@PathVariable String name) throws Exception {
        return store.delete(strip(name)) ? ResponseEntity.ok(Map.of("ok", true)) : notFound();
    }

    static String strip(String name) { return name.replaceAll("\\.(fits|jpg)$", ""); }

    static ResponseEntity<?> notFound() {
        return ResponseEntity.status(404).contentType(MediaType.APPLICATION_JSON).body(Map.of("error", "introuvable"));
    }
}
