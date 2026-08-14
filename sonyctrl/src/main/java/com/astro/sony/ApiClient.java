package com.astro.sony;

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
import java.util.function.Consumer;

/**
 * Envoi des previews à SkyHub, même contrat que les autres logiciels de capture :
 * POST {base}/preview {"name","camera","camera_id","role","date","exposure_us","gain",
 *                      "offset","width","height","format":"jpeg","data":base64}
 */
public final class ApiClient {

    public volatile String base = "http://localhost:8080/api";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper om = new ObjectMapper();

    public void postPreview(String name, String camera, String cameraId, String role,
                            long expUs, int iso, BufferedImage img, Consumer<Boolean> done) {
        Thread.ofVirtual().start(() -> {
            try {
                var bos = new ByteArrayOutputStream();
                ImageIO.write(toRgb(img), "jpg", bos);
                var m = new HashMap<String, Object>();
                m.put("name", name);
                m.put("camera", camera);
                if (cameraId != null) m.put("camera_id", cameraId);
                if (role != null) m.put("role", role);
                m.put("date", Instant.now().toString());
                m.put("exposure_us", expUs);
                m.put("gain", iso);          // pour un reflex, l'ISO joue le rôle du gain
                m.put("offset", 0);
                m.put("width", img.getWidth());
                m.put("height", img.getHeight());
                m.put("format", "jpeg");
                m.put("data", Base64.getEncoder().encodeToString(bos.toByteArray()));
                var rq = HttpRequest.newBuilder(URI.create(base + "/preview"))
                        .timeout(Duration.ofSeconds(20))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(om.writeValueAsString(m))).build();
                done.accept(http.send(rq, HttpResponse.BodyHandlers.ofString()).statusCode() / 100 == 2);
            } catch (Exception e) { done.accept(false); }
        });
    }

    /** ImageIO n'écrit pas de JPEG depuis une image avec canal alpha. */
    private static BufferedImage toRgb(BufferedImage in) {
        if (in.getType() == BufferedImage.TYPE_INT_RGB || in.getType() == BufferedImage.TYPE_3BYTE_BGR) return in;
        var out = new BufferedImage(in.getWidth(), in.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = out.createGraphics();
        g.drawImage(in, 0, 0, null);
        g.dispose();
        return out;
    }
}
