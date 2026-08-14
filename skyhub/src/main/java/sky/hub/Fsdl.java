package sky.hub;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Génère des slides Frogans FSDL 4.0 d'après la grammaire réelle :
 *  - fond : auxfile (fetch='retrieve') -> resimage size 640,480 -> layer leapout='all'
 *  - texte : restext regroupant plusieurs <text> empilés (stacking='rows-ttb', linespace)
 *  - layer : leapout='lead', pos = point d'ancrage, align (center-top, center-middle, left-top...)
 *  - boutons : button goto='frogans-site' address='SITE*slide' avec layers selected/not-selected
 *
 * Repere : slide 640x480. Le nom du site Frogans est configurable.
 */
public class Fsdl {
    // En-tête de slide auto-rafraîchissant : le Player recharge home.fsdl toutes les 5 s.
    static final String HEAD = "<?xml version='1.0' encoding='UTF-8'?>\n<frogans-fsdl version='4.0'>\n"
            + "  <slide kind='display' expire='yes' delay='5' autoretry='silent-limited' maxretries='4'>\n"
            + "    <next file='/home.fsdl' fetch='retrieve'/>\n";
    static final String FOOT = "  </slide>\n</frogans-fsdl>\n";

    final String site;
    public Fsdl(String site) { this.site = site; }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&apos;");
    }

    String background() {
        return "    <!-- background -->\n"
             + "    <auxfile auxid='bg' file='/bk.png' fetch='retrieve' usecache='yes'/>\n"
             + "    <resimage resid='bg-r' size='640,480' auxref='bg' selection='entire' aspect='base'/>\n"
             + "    <layer combine='add' leapout='all' resref='bg-r' pos='0,0'/>\n";
    }

    String fonts() {
        return "    <setfont fontid='fo-title' name='DejaVu-Sans-Mono/Book' height='24.0' color='#ffffff'/>\n"
             + "    <setfont fontid='fo-data' name='DejaVu-Sans/Book' height='14.0' color='#ffffff'/>\n"
             + "    <setfont fontid='fo-btn' name='DejaVu-Sans/Bold' height='12.0' color='#ffffff'/>\n";
    }

    String title(String t) {
        return "    <restext resid='title' size='560,60' stacking='rows-ttb' fontref='fo-title' textalign='center' linespace='30'>\n"
             + "      <text>" + esc(t) + "</text>\n"
             + "    </restext>\n"
             + "    <layer combine='add' leapout='lead' resref='title' pos='320,30' align='center-top'/>\n";
    }

    String dataLines(List<String> lines) {
        var sb = new StringBuilder();
        sb.append("    <restext resid='datas' size='560,360' stacking='rows-ttb' fontref='fo-data' textalign='center' linespace='34'>\n");
        if (lines.isEmpty()) sb.append("      <text>-</text>\n");
        for (String l : lines) sb.append("      <text>").append(esc(l)).append("</text>\n");
        sb.append("    </restext>\n");
        sb.append("    <layer combine='add' leapout='lead' resref='datas' pos='320,270' align='center-middle'/>\n");
        return sb.toString();
    }

    String vignette(String idBase, String filename, int w, int h, int x, int y, String align) {
        return "    <auxfile auxid='" + idBase + "' file='/" + esc(filename) + "' fetch='retrieve' usecache='yes'/>\n"
             + "    <resimage resid='" + idBase + "-r' size='" + w + "," + h + "' auxref='" + idBase + "' selection='entire' aspect='base'/>\n"
             + "    <layer combine='add' leapout='lead' resref='" + idBase + "-r' pos='" + x + "," + y + "' align='" + align + "'/>\n";
    }

    String slide(String body) { return HEAD + background() + fonts() + body + FOOT; }

    /**
     * Menu : redirige vers les sites Frogans. `targets` associe chaque entrée
     * (telescope/camera/cible/meteo) à l'adresse de bouton (ex. "site-2" ou "telescope").
     * Une entrée absente de la map n'est pas affichée (ex. météo retirée en mode site1).
     */
    public String menu(java.util.LinkedHashMap<String, String> targets) {
        var sb = new StringBuilder();
        sb.append("    <setfont fontid='fo-menu' name='DejaVu-Sans-Mono/Book' height='18.0' color='#fbff00'/>\n");
        sb.append("    <restext resid='title' size='500,100' stacking='rows-ttb' fontref='fo-menu' textalign='center' linespace='50'>\n")
          .append("      <text>Menu</text>\n    </restext>\n");
        // libellés affichés selon la clé
        var labels = java.util.Map.of("telescope", "Telescope", "camera", "Camera", "cible", "Cible", "meteo", "Meteo");
        sb.append("    <resdraw resid='lien-bg' size='600,50' color='#033f66' figure='fill-roundrect' round='20,20'/>\n");
        for (var e : targets.entrySet()) {
            String key = e.getKey(), label = labels.getOrDefault(key, key);
            sb.append("    <restext resid='text-").append(key).append("' size='320,31' stacking='rows-ttb' fontref='fo-data' textalign='center' linespace='31'>\n")
              .append("      <text>").append(esc(label)).append("</text>\n    </restext>\n")
              .append("    <restext resid='text-").append(key).append("-hover' size='320,31' stacking='rows-ttb' fontref='fo-data' textalign='center' linespace='31'>\n")
              .append("      <text>- ").append(esc(label)).append(" -</text>\n    </restext>\n");
        }
        int y = 110;
        for (var e : targets.entrySet()) {
            String key = e.getKey(), addr = e.getValue();
            sb.append("    <button goto='frogans-site' address='").append(esc(site)).append("*").append(esc(addr)).append("'>\n")
              .append("      <layer combine='add' leapout='lead' visible='always' resref='lien-bg' pos='320,").append(y).append("' align='center-middle'/>\n")
              .append("      <layer combine='clip' leapout='lead' resref='text-").append(key).append("-hover' pos='320,").append(y).append("' align='center-middle' visible='selected'/>\n")
              .append("      <layer combine='clip' leapout='lead' resref='text-").append(key).append("' pos='320,").append(y).append("' align='center-middle' visible='not-selected'/>\n")
              .append("    </button>\n");
            y += 60;
        }
        sb.append("    <layer combine='add' leapout='lead' resref='title' pos='320,30' align='center-top'/>\n");
        return slide(sb.toString());
    }

    public String telescope(JsonNode p) {
        var lines = new ArrayList<String>();
        if (p == null || p.has("error")) lines.add("Telescope injoignable");
        else {
            lines.add("Monture : " + p.path("name").asText("-"));
            lines.add(String.format("AD (RA) : %.4f deg", p.path("ra").asDouble()));
            lines.add(String.format("Dec (Dec) : %.4f deg", p.path("dec").asDouble()));
            lines.add("Suivi : " + (p.path("tracking").asBoolean() ? "actif" : "arrete"));
            lines.add("Alignement : " + (p.path("aligned").asBoolean() ? "alignee" : "non alignee"));
        }
        return slide(title("Telescope / monture") + dataLines(lines));
    }

    /** Une seule caméra (la première ou celle choisie dans le dashboard) avec grande vignette. */
    public String camera(JsonNode c) {
        var sb = new StringBuilder(title("Camera"));
        if (c == null) {
            sb.append(dataLines(List.of("Aucune image recue")));
            return slide(sb.toString());
        }
        String n = c.path("name").asText("").replaceAll("\\.fits$", "").toLowerCase();
        String cam = c.path("camera").asText("camera");
        String role = c.path("role").asText("imagerie");
        double exp = c.path("exposure_us").asLong() / 1e6;
        // grande vignette centrée
        sb.append(vignette("cam0", n + ".jpg", 400, 300, 320, 90, "center-top"));
        // infos sous l'image
        sb.append("    <restext resid='caml' size='560,60' stacking='rows-ttb' fontref='fo-data' textalign='center' linespace='26'>\n")
          .append("      <text>").append(esc(cam)).append("  [").append(esc(role)).append("]</text>\n")
          .append("      <text>").append(esc(String.format("pose %.1fs - gain %s - %sx%s", exp,
                  c.path("gain").asText("-"), c.path("width").asText("?"), c.path("height").asText("?")))).append("</text>\n")
          .append("    </restext>\n")
          .append("    <layer combine='add' leapout='lead' resref='caml' pos='320,400' align='center-top'/>\n");
        return slide(sb.toString());
    }

    public String cible(JsonNode t) {
        var lines = new ArrayList<String>();
        boolean none = t == null || (t.path("target").isNull() && !t.has("name"));
        if (none) lines.add("Aucune cible designee");
        else {
            lines.add("Objet : " + t.path("name").asText("sans nom"));
            lines.add("Action : " + t.path("action").asText("-"));
            if (t.has("ra")) lines.add(String.format("AD (RA) : %.4f deg", t.path("ra").asDouble()));
            if (t.has("dec")) lines.add(String.format("Dec (Dec) : %.4f deg", t.path("dec").asDouble()));
        }
        return slide(title("Cible en cours") + dataLines(lines));
    }

    public String meteo(JsonNode w, int idx) {
        var lines = new ArrayList<String>();
        if (w == null || w.has("error") || !w.has("hourly")) lines.add("Meteo indisponible");
        else {
            JsonNode H = w.path("hourly");
            lines.add(String.format("Temperature : %.0f deg C", H.path("temperature_2m").path(idx).asDouble()));
            lines.add("Couverture nuageuse : " + H.path("cloud_cover").path(idx).asInt() + " %");
            lines.add("Humidite : " + H.path("relative_humidity_2m").path(idx).asInt() + " %");
            lines.add(String.format("Vent : %.0f km/h", H.path("wind_speed_10m").path(idx).asDouble()));
            lines.add(String.format("Precipitations : %.1f mm", H.path("precipitation").path(idx).asDouble()));
        }
        return slide(title("Meteo dans 1 h") + dataLines(lines));
    }
}
