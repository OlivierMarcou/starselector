package sky.hub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Cinq sites Frogans locaux, chacun dans son propre dossier network-....site-...
 * sous {fsdl.root}/frogans-sites/{menu,camera,telescope,cible,meteo}/.
 * Chaque site a son home.fsdl, regénéré sur disque toutes les 5 s (et servi par HTTP).
 *
 *   menu       -> redirige (boutons) vers les autres sites
 *   telescope  -> infos monture
 *   camera     -> une caméra (la première, ou fsdl.camera_id)
 *   cible      -> cible en cours
 *   meteo      -> météo dans 1 h
 *
 * Les .fsdl s'auto-rafraîchissent côté Player (expire/delay + <next>).
 */
@RestController
@RequestMapping("/fsdl")
public class FsdlController {
    final PreviewStore store;
    final ObjectMapper om = new ObjectMapper();
    final RestClient http = RestClient.builder().build();
    final Fsdl gen;
    final int port;
    final Path root;                 // .../frogans-sites
    volatile String cameraId;        // caméra à afficher ; vide = la première

    // dossier network-....site-... pour chaque site (fournis par l'utilisateur)
    final Map<String, String> siteDirs;     // clé logique -> sous-chemin "{niveau}/{network-...}"
    final java.util.LinkedHashMap<String, String> menuTargets;  // entrée -> adresse de bouton
    final boolean withMeteo;
    final String fixedMenu;          // menu figé (mode site1) ; null = menu généré

    public FsdlController(PreviewStore store,
                          @Value("${fsdl.site:test}") String site,
                          @Value("${fsdl.root:}") String rootDir,
                          @Value("${fsdl.camera_id:}") String cameraId,
                          @Value("${fsdl.path.menu:}") String pMenu,
                          @Value("${fsdl.path.camera:}") String pCamera,
                          @Value("${fsdl.path.telescope:}") String pTelescope,
                          @Value("${fsdl.path.cible:}") String pCible,
                          @Value("${fsdl.path.meteo:}") String pMeteo,
                          @Value("${fsdl.menu.telescope:telescope}") String mTelescope,
                          @Value("${fsdl.menu.camera:camera}") String mCamera,
                          @Value("${fsdl.menu.cible:cible}") String mCible,
                          @Value("${fsdl.menu.meteo:meteo}") String mMeteo,
                          @Value("${fsdl.with_meteo:true}") boolean withMeteo,
                          @Value("${fsdl.menu_resource:}") String menuResource,
                          @Value("${server.port:8080}") int port) {
        this.store = store; this.gen = new Fsdl(site); this.port = port;
        this.cameraId = cameraId == null ? "" : cameraId.trim();
        this.withMeteo = withMeteo;
        this.fixedMenu = loadResource(menuResource);
        this.root = (rootDir == null || rootDir.isBlank()) ? null
                : Path.of(rootDir.replaceFirst("^~", System.getProperty("user.home")));
        // chemins relatifs sous {root} : ex "menu/network-..." (défaut) ou "site-1/network-..." (mode site1)
        var dirs = new java.util.HashMap<String, String>();
        dirs.put("menu", pMenu.isBlank() ? "menu/network-default-menu" : pMenu);
        dirs.put("camera", pCamera.isBlank() ? "camera/network-default-camera" : pCamera);
        dirs.put("telescope", pTelescope.isBlank() ? "telescope/network-default-telescope" : pTelescope);
        dirs.put("cible", pCible.isBlank() ? "cible/network-default-cible" : pCible);
        if (withMeteo) dirs.put("meteo", pMeteo.isBlank() ? "meteo/network-default-meteo" : pMeteo);
        this.siteDirs = dirs;
        // ordre d'affichage du menu : camera, telescope, cible, (meteo)
        var t = new java.util.LinkedHashMap<String, String>();
        t.put("camera", mCamera);
        t.put("telescope", mTelescope);
        t.put("cible", mCible);
        if (withMeteo) t.put("meteo", mMeteo);
        this.menuTargets = t;
    }

    /** Dossier de sauvegarde d'un site : {root}/{chemin relatif configuré}/ . */
    Path dirOf(String site) {
        String sub = siteDirs.get(site);
        if (root == null || sub == null || sub.isBlank()) return null;
        Path d = root.resolve(sub);
        try { Files.createDirectories(d); return d; }
        catch (Exception e) { System.err.println("FSDL : dossier " + d + " inaccessible : " + e.getMessage()); return null; }
    }

    void persist(String site, String filename, String body) {
        Path d = dirOf(site);
        if (d == null) return;
        try { Files.writeString(d.resolve(filename), body); }
        catch (Exception e) { System.err.println("FSDL : échec écriture " + site + "/" + filename + " : " + e.getMessage()); }
    }

    String local(String path) {
        try { return http.get().uri("http://localhost:" + port + path).retrieve().body(String.class); }
        catch (Exception e) { return null; }
    }

    JsonNode json(String path) {
        try { String s = local(path); return s == null ? null : om.readTree(s); }
        catch (Exception e) { return null; }
    }

    ResponseEntity<String> fsdl(String body) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/fsdl+xml")).body(body);
    }

    // --- caméra à afficher : celle de fsdl.camera_id si présente, sinon la première ---
    JsonNode pickCamera() {
        try {
            List<JsonNode> cams = store.cameras(6);
            if (cams.isEmpty()) return null;
            if (!cameraId.isBlank())
                for (JsonNode c : cams)
                    if (cameraId.equals(c.path("camera_id").asText()) || cameraId.equals(c.path("camera").asText()))
                        return c;
            return cams.get(0);
        } catch (Exception e) { return null; }
    }

    /** Permet au dashboard de choisir la caméra affichée dans le site Frogans. */
    @PutMapping("/camera-selection")
    public Map<String, String> selectCamera(@RequestBody JsonNode n) {
        cameraId = n.path("camera_id").asText("").trim();
        return Map.of("camera_id", cameraId);
    }

    /** Charge une ressource du classpath (ex. menu figé). Retourne null si absente/vide. */
    static String loadResource(String name) {
        if (name == null || name.isBlank()) return null;
        try (var in = FsdlController.class.getResourceAsStream("/" + name)) {
            return in == null ? null : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    // --- contenu de chaque site (HTTP + régénération) ---
    String menuBody()      { return fixedMenu != null ? fixedMenu : gen.menu(menuTargets); }
    String telescopeBody() { return gen.telescope(json("/api/position")); }
    String cameraBody()    { return gen.camera(pickCamera()); }
    String cibleBody()     { return gen.cible(json("/api/target")); }
    String meteoBody()     { JsonNode w = json("/api/weather"); return gen.meteo(w, nearestHourPlus1(w)); }

    @GetMapping(value = {"", "/", "/menu.fsdl"})
    public ResponseEntity<String> menu() { String b = menuBody(); persist("menu", "home.fsdl", b); return fsdl(b); }

    @GetMapping("/telescope.fsdl")
    public ResponseEntity<String> telescope() { String b = telescopeBody(); persist("telescope", "home.fsdl", b); return fsdl(b); }

    @GetMapping("/camera.fsdl")
    public ResponseEntity<String> camera() { String b = cameraBody(); persist("camera", "home.fsdl", b); return fsdl(b); }

    @GetMapping("/cible.fsdl")
    public ResponseEntity<String> cible() { String b = cibleBody(); persist("cible", "home.fsdl", b); return fsdl(b); }

    @GetMapping("/meteo.fsdl")
    public ResponseEntity<String> meteo() { String b = meteoBody(); persist("meteo", "home.fsdl", b); return fsdl(b); }

    /** Régénère et sauvegarde les cinq sites + leurs fonds. */
    @GetMapping("/generate")
    public ResponseEntity<?> generateAll() {
        generate();
        var sites = new java.util.ArrayList<>(List.of("menu", "telescope", "camera", "cible"));
        if (withMeteo) sites.add("meteo");
        return ResponseEntity.ok(Map.of("root", root == null ? "(désactivé)" : root.toString(), "sites", sites));
    }

    public void generate() {
        persist("menu", "home.fsdl", menuBody());
        persist("telescope", "home.fsdl", telescopeBody());
        persist("camera", "home.fsdl", cameraBody());
        persist("cible", "home.fsdl", cibleBody());
        if (withMeteo) persist("meteo", "home.fsdl", meteoBody());
        var sites = new java.util.ArrayList<>(List.of("menu", "telescope", "camera", "cible"));
        if (withMeteo) sites.add("meteo");
        for (String s : sites) writeBackground(s);
        writeCameraImage();
    }

    /** Copie l'image de la caméra affichée dans le dossier du site camera, sous le nom référencé par le slide. */
    void writeCameraImage() {
        Path d = dirOf("camera");
        if (d == null) return;
        try {
            JsonNode c = pickCamera();
            if (c == null) return;
            String n = c.path("name").asText("").replaceAll("\\.fits$", "");
            byte[] img = store.image(n);          // le store indexe par le nom réel
            if (img == null) return;
            String lower = n.toLowerCase() + ".jpg";   // nom de fichier référencé par le slide
            // retire les jpg précédents (noms horodatés) pour ne pas encombrer le dossier
            try (var s = Files.list(d)) {
                s.filter(p -> p.toString().endsWith(".jpg")).forEach(p -> { try { Files.delete(p); } catch (Exception ignore) {} });
            }
            Files.write(d.resolve(lower), img);
        } catch (Exception ignore) {}
    }

    // --- régénération automatique toutes les 5 secondes ---
    @Scheduled(fixedRate = 5000)
    public void tick() { if (root != null) generate(); }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (root == null) return;
        generate();
        System.out.println("FSDL : cinq sites générés sous " + root + " (rafraîchis toutes les 5 s)");
    }

    static int nearestHourPlus1(JsonNode w) {
        if (w == null || !w.has("hourly")) return 0;
        JsonNode times = w.path("hourly").path("time");
        long target = System.currentTimeMillis() + 3600_000L;
        int best = 0; long bd = Long.MAX_VALUE;
        for (int i = 0; i < times.size(); i++) {
            try {
                long t = java.time.LocalDateTime.parse(times.get(i).asText())
                        .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
                long d = Math.abs(t - target);
                if (d < bd) { bd = d; best = i; }
            } catch (Exception ignore) {}
        }
        return best;
    }

    /** Image de preview servie pour les slides caméra (et copiée dans le dossier du site caméra). */
    @GetMapping(value = "/img/{filename}", produces = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<byte[]> img(@PathVariable String filename) throws Exception {
        String name = filename.replaceAll("\\.(jpg|jpeg|fits|png)$", "");
        byte[] b = store.image(name);
        return b == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(b);
    }

    /** Fond d'un site : fichier custom s'il existe, sinon dégradé généré. */
    @GetMapping(value = "/bk.png", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> background() throws Exception {
        return ResponseEntity.ok(makeBackground());
    }

    void writeBackground(String site) {
        Path d = dirOf(site);
        if (d == null) return;
        try {
            Path f = d.resolve("bk.png");
            if (!Files.exists(f)) Files.write(f, makeBackground());
        } catch (Exception ignore) {}
    }

    byte[] makeBackground() throws Exception {
        int w = 640, h = 480;
        var img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new java.awt.GradientPaint(0, 0, new java.awt.Color(0x0f3a63), 0, h, new java.awt.Color(0x0a2540)));
        g.fillRoundRect(16, 16, w - 32, h - 32, 40, 40);
        g.setColor(new java.awt.Color(0x0c2c50));
        g.fillRoundRect(16, 16, w - 32, 70, 40, 40);
        g.fillRect(16, 56, w - 32, 30);
        g.dispose();
        var bos = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", bos);
        return bos.toByteArray();
    }
}
