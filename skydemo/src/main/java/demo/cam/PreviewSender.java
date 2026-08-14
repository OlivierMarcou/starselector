package demo.cam;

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
import java.util.function.Consumer;

/** Envoie les previews simulés à SkyHub, format identique à ASI Capture. */
public class PreviewSender {
    public volatile String base = "http://localhost:8080/api";
    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    final ObjectMapper om = new ObjectMapper();

    public void send(String name, String camera, long expUs, BufferedImage img, Consumer<Boolean> done) {
        send(name, camera, camera, "imagerie", expUs, img, done);
    }

    public void send(String name, String camera, String cameraId, String role, long expUs,
                     BufferedImage img, Consumer<Boolean> done) {
        Thread.ofVirtual().start(() -> {
            try {
                var bos = new ByteArrayOutputStream();
                ImageIO.write(img, "jpg", bos);
                var m = new java.util.HashMap<String, Object>();
                m.put("name", name); m.put("camera", camera);
                m.put("camera_id", cameraId); m.put("role", role);
                m.put("date", Instant.now().toString());
                m.put("exposure_us", expUs); m.put("gain", 0); m.put("offset", 0);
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
