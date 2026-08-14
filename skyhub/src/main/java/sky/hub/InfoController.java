package sky.hub;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * GET /api/target  -> dernière cible (goto/sync) ou {"target":null}
 * GET /api/weather -> météo dans 1h au lieu configuré (proxy Open-Meteo, sans clé API)
 *   params optionnels : lat, lon (sinon valeurs de application.properties)
 */
@RestController
@RequestMapping("/api")
public class InfoController {
    final PreviewStore store;
    final RestClient http = RestClient.builder().build();
    final double defLat, defLon;

    public InfoController(PreviewStore store,
                          @Value("${site.lat:48.8566}") double lat,
                          @Value("${site.lon:2.3522}") double lon) {
        this.store = store; this.defLat = lat; this.defLon = lon;
    }

    @GetMapping("/target")
    public ResponseEntity<?> target() {
        JsonNode t = store.target();
        return ResponseEntity.ok(t == null ? Map.of("target", (Object) null) : t);
    }

    @GetMapping("/weather")
    public ResponseEntity<String> weather(@RequestParam(required = false) Double lat,
                                          @RequestParam(required = false) Double lon) {
        double la = lat != null ? lat : defLat, lo = lon != null ? lon : defLon;
        String url = "https://api.open-meteo.com/v1/forecast?latitude=" + la + "&longitude=" + lo
                + "&hourly=temperature_2m,relative_humidity_2m,cloud_cover,wind_speed_10m,weather_code,precipitation"
                + "&forecast_days=1&timezone=auto";
        try {
            String body = http.get().uri(url).retrieve().body(String.class);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(body);
        } catch (Exception e) {
            return ResponseEntity.status(503).contentType(MediaType.APPLICATION_JSON)
                    .body("{\"error\":\"service météo injoignable\"}");
        }
    }
}
