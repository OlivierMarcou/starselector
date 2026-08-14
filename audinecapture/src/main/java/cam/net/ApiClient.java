package cam.net;

import com.fasterxml.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * POST {base}/preview
 * {"name","camera","camera_id","role","date","exposure_us","gain","offset","width","height","format":"jpeg","data":base64}
 * camera_id et role sont optionnels (le serveur les déduit sinon).
 */
public class ApiClient {
    public volatile String base = "http://localhost:8080/api";
    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    final ObjectMapper om = new ObjectMapper();

    public void postPreview(String name, String camera, long expUs, int gain, int offset,
                            BufferedImage img, Consumer<Boolean> done) {
        postPreview(name, camera, null, null, expUs, gain, offset, img, done);
    }

    /** Variante multi-caméras : cameraId distingue deux caméras de même modèle ; role = "imagerie" ou "guidage". */
    public void postPreview(String name, String camera, String cameraId, String role,
                            long expUs, int gain, int offset, BufferedImage img, Consumer<Boolean> done) {
        Thread.ofVirtual().start(() -> {
            try {
                var bos = new ByteArrayOutputStream();
                ImageIO.write(img, "jpg", bos);
                var m = new HashMap<String, Object>();
                m.put("name", name); m.put("camera", camera);
                if (cameraId != null) m.put("camera_id", cameraId);
                if (role != null) m.put("role", role);
                m.put("date", Instant.now().toString());
                m.put("exposure_us", expUs); m.put("gain", gain); m.put("offset", offset);
                m.put("width", img.getWidth()); m.put("height", img.getHeight());
                m.put("format", "jpeg");
                m.put("data", Base64.getEncoder().encodeToString(bos.toByteArray()));
                String body = om.writeValueAsString(m);
                var rq = HttpRequest.newBuilder(URI.create(base + "/preview"))
                        .timeout(Duration.ofSeconds(20))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                done.accept(http.send(rq, HttpResponse.BodyHandlers.ofString()).statusCode() / 100 == 2);
            } catch (Exception e) { done.accept(false); }
        });
    }
}
