package com.astro.sony;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.*;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Sony A7S (et boîtiers Sony Remote API) en WiFi : le boîtier crée un point d'accès,
 * on s'y connecte, on le découvre en SSDP, puis on dialogue en JSON-RPC sur /sony/camera.
 * Le liveview est un flux MJPEG propriétaire (en-tête Sony de 136 octets par trame).
 */
public final class SonyWifiTransport implements CameraTransport {

    private static final String SSDP_ADDR = "239.255.255.250";
    private static final int SSDP_PORT = 1900;
    private static final String ST = "urn:schemas-sony-com:service:ScalarWebAPI:1";

    private final ObjectMapper om = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    private String endpoint;              // ex. http://192.168.122.1:8080/sony/camera
    private volatile boolean connected;
    private volatile boolean liveRunning;
    private Thread liveThread;
    private int rpcId = 1;

    @Override public String name() { return "Sony A7S (WiFi)"; }

    @Override public void connect() throws Exception {
        endpoint = discover();
        if (endpoint == null)
            throw new IllegalStateException(
                    "Boîtier Sony introuvable. Vérifiez que le PC est connecté au WiFi de l'appareil " +
                    "(Menu > Application > Smart Remote).");
        call("startRecMode");
        connected = true;
    }

    /** Découverte SSDP du service ScalarWebAPI, puis lecture du Device Description XML. */
    private String discover() throws Exception {
        String msg = "M-SEARCH * HTTP/1.1\r\n"
                + "HOST: " + SSDP_ADDR + ":" + SSDP_PORT + "\r\n"
                + "MAN: \"ssdp:discover\"\r\n"
                + "MX: 2\r\n"
                + "ST: " + ST + "\r\n\r\n";
        try (DatagramSocket sock = new DatagramSocket()) {
            sock.setSoTimeout(4000);
            byte[] b = msg.getBytes(StandardCharsets.US_ASCII);
            sock.send(new DatagramPacket(b, b.length, InetAddress.getByName(SSDP_ADDR), SSDP_PORT));
            byte[] buf = new byte[2048];
            long end = System.currentTimeMillis() + 4000;
            while (System.currentTimeMillis() < end) {
                var p = new DatagramPacket(buf, buf.length);
                try { sock.receive(p); } catch (SocketTimeoutException e) { break; }
                String resp = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                for (String line : resp.split("\r\n")) {
                    if (line.toUpperCase().startsWith("LOCATION:")) {
                        String dd = line.substring(9).trim();
                        String ep = parseDeviceDescription(dd);
                        if (ep != null) return ep;
                    }
                }
            }
        }
        return null;
    }

    private String parseDeviceDescription(String url) {
        try {
            var rq = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5)).GET().build();
            String xml = http.send(rq, HttpResponse.BodyHandlers.ofString()).body();
            // <av:X_ScalarWebAPI_Service> ... <av:X_ScalarWebAPI_ActionList_URL>http://ip:port/sony</...>
            int i = xml.indexOf("X_ScalarWebAPI_ActionList_URL");
            if (i < 0) return null;
            int s = xml.indexOf('>', i) + 1, e = xml.indexOf('<', s);
            return xml.substring(s, e).trim() + "/camera";
        } catch (Exception e) { return null; }
    }

    private synchronized JsonNode call(String method, Object... params) throws Exception {
        String body = om.writeValueAsString(java.util.Map.of(
                "method", method, "params", List.of(params), "id", rpcId++, "version", "1.0"));
        var rq = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        String resp = http.send(rq, HttpResponse.BodyHandlers.ofString()).body();
        JsonNode n = om.readTree(resp);
        if (n.has("error"))
            throw new IllegalStateException("Sony API " + method + " : " + n.get("error").toString());
        return n.path("result");
    }

    @Override public void disconnect() {
        stopLiveview();
        try { if (connected) call("stopRecMode"); } catch (Exception ignore) {}
        connected = false;
    }

    @Override public boolean isConnected() { return connected; }

    @Override public List<String> isoValues() throws Exception {
        return stringList(call("getAvailableIsoSpeedRate"), 1);
    }

    @Override public List<String> shutterValues() throws Exception {
        return stringList(call("getAvailableShutterSpeed"), 1);
    }

    /** result = [courant, [liste...]] */
    private List<String> stringList(JsonNode result, int idx) {
        var out = new ArrayList<String>();
        JsonNode arr = result.path(idx);
        if (arr.isArray()) for (JsonNode v : arr) out.add(v.asText());
        return out;
    }

    @Override public void setIso(String value) throws Exception { call("setIsoSpeedRate", value); }

    @Override public void setShutter(String value) throws Exception { call("setShutterSpeed", value); }

    @Override public boolean supportsLiveview() { return true; }

    @Override public void startLiveview(Consumer<BufferedImage> frameSink) throws Exception {
        if (liveRunning) return;
        String url = call("startLiveview").path(0).asText();
        liveRunning = true;
        liveThread = new Thread(() -> readMjpeg(url, frameSink), "sony-liveview");
        liveThread.setDaemon(true);
        liveThread.start();
    }

    /**
     * Flux liveview Sony : pour chaque trame, en-tête commun (8 octets) + en-tête payload
     * (128 octets, dont la taille JPEG sur 3 octets) puis les données JPEG.
     */
    private void readMjpeg(String url, Consumer<BufferedImage> sink) {
        try (InputStream in = URI.create(url).toURL().openStream()) {
            byte[] common = new byte[8], payload = new byte[128];
            while (liveRunning) {
                if (!readFully(in, common)) break;
                if (!readFully(in, payload)) break;
                int size = ((payload[4] & 0xFF) << 16) | ((payload[5] & 0xFF) << 8) | (payload[6] & 0xFF);
                int pad = payload[7] & 0xFF;
                byte[] jpeg = new byte[size];
                if (!readFully(in, jpeg)) break;
                if (pad > 0) in.skipNBytes(pad);
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(jpeg));
                if (img != null) sink.accept(img);
            }
        } catch (Exception ignore) {
            // flux coupé (déconnexion, arrêt du liveview) : sortie silencieuse
        }
    }

    private static boolean readFully(InputStream in, byte[] buf) throws Exception {
        int off = 0;
        while (off < buf.length) {
            int r = in.read(buf, off, buf.length - off);
            if (r < 0) return false;
            off += r;
        }
        return true;
    }

    @Override public void stopLiveview() {
        liveRunning = false;
        try { if (connected) call("stopLiveview"); } catch (Exception ignore) {}
        if (liveThread != null) liveThread.interrupt();
    }

    @Override public Path capture(Path destDir) throws Exception {
        JsonNode r = call("actTakePicture");
        String url = r.path(0).path(0).asText(null);
        if (url == null) return null;
        Files.createDirectories(destDir);
        String fn = url.substring(url.lastIndexOf('/') + 1);
        if (fn.contains("?")) fn = fn.substring(0, fn.indexOf('?'));
        Path out = destDir.resolve(fn);
        try (InputStream in = URI.create(url).toURL().openStream()) {
            Files.copy(in, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        return out;
    }
}
