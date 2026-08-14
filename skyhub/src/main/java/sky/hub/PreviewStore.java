package sky.hub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** Stockage previews : {dir}/previews/{name}.jpg + {name}.json (métadonnées sans le base64). */
@Component
public class PreviewStore {
    final ObjectMapper om = new ObjectMapper();
    final Path dir;

    public PreviewStore(@Value("${hub.storage}") String storage) throws IOException {
        dir = Path.of(storage, "previews");
        Files.createDirectories(dir);
    }

    /** Nom de fichier sûr uniquement. */
    static String safe(String name) {
        if (name == null || name.isBlank() || !name.matches("[A-Za-z0-9._-]+") || name.contains(".."))
            throw new IllegalArgumentException("nom invalide");
        return name;
    }

    public synchronized void save(JsonNode body) throws IOException {
        String name = safe(body.path("name").asText("")).replaceAll("\\.fits$", "");
        byte[] jpeg = Base64.getDecoder().decode(body.path("data").asText(""));
        if (jpeg.length == 0) throw new IllegalArgumentException("image vide");
        Files.write(dir.resolve(name + ".jpg"), jpeg);
        ObjectNode meta = body.deepCopy();
        meta.remove("data");
        meta.put("size", jpeg.length);
        // identité de caméra : camera_id explicite, sinon le nom matériel ; rôle déduit si absent
        String cam = meta.path("camera").asText("caméra");
        if (!meta.hasNonNull("camera_id")) meta.put("camera_id", cam);
        if (!meta.hasNonNull("role")) meta.put("role", guessRole(cam, meta.path("camera_id").asText()));
        om.writerWithDefaultPrettyPrinter().writeValue(dir.resolve(name + ".json").toFile(), meta);
    }

    static String guessRole(String name, String id) {
        String s = (name + " " + id).toLowerCase();
        return s.matches(".*(guid|guide|oag|mini|asi120|asi174|asi178|asi220|asi290|asi462).*") ? "guidage" : "imagerie";
    }

    /** Dernier preview (métadonnées) de chaque caméra, imagerie d'abord, max `limit` caméras. */
    public List<JsonNode> cameras(int limit) throws IOException {
        var latest = new LinkedHashMap<String, JsonNode>();
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(p -> p.toString().endsWith(".json"))
                    .sorted(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed())
                    .map(p -> { try { return om.readTree(p.toFile()); } catch (IOException e) { return null; } })
                    .filter(Objects::nonNull)
                    .forEach(n -> latest.putIfAbsent(n.path("camera_id").asText(n.path("camera").asText("?")), n));
        }
        return latest.values().stream()
                .sorted(Comparator.comparing((JsonNode n) -> !"imagerie".equals(n.path("role").asText()))
                        .thenComparing(n -> n.path("camera_id").asText()))
                .limit(limit)
                .toList();
    }

    public List<JsonNode> list(int limit) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.toString().endsWith(".json"))
                    .sorted(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed())
                    .limit(limit)
                    .map(p -> { try { return om.readTree(p.toFile()); } catch (IOException e) { return null; } })
                    .filter(n -> n != null)
                    .toList();
        }
    }

    public JsonNode meta(String name) throws IOException {
        Path p = dir.resolve(safe(name) + ".json");
        if (!Files.exists(p)) return null;
        return om.readTree(p.toFile());
    }

    public byte[] image(String name) throws IOException {
        Path p = dir.resolve(safe(name) + ".jpg");
        return Files.exists(p) ? Files.readAllBytes(p) : null;
    }

    public boolean delete(String name) throws IOException {
        boolean a = Files.deleteIfExists(dir.resolve(safe(name) + ".jpg"));
        boolean b = Files.deleteIfExists(dir.resolve(safe(name) + ".json"));
        return a || b;
    }

    public long count() {
        try (Stream<Path> s = Files.list(dir)) { return s.filter(p -> p.toString().endsWith(".json")).count(); }
        catch (IOException e) { return 0; }
    }

    // --- cible courante (dernier goto/sync) ---
    volatile JsonNode currentTarget;

    public void rememberTarget(String body, String action) {
        try {
            ObjectNode t = (ObjectNode) om.readTree(body);
            t.put("action", action);
            t.put("since", java.time.Instant.now().toString());
            currentTarget = t;
        } catch (Exception ignore) {}
    }

    public JsonNode target() { return currentTarget; }
}
