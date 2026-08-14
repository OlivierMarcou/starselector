package cam.indi;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Client INDI minimal (TCP 7624). Le flux est une suite d'éléments XML sans racine :
 * extraction par suivi de profondeur, parsing DOM élément par élément.
 */
public class IndiClient implements AutoCloseable {

    public static class NumberVec {
        public String device, name, label, perm, state;
        public final LinkedHashMap<String, Double> values = new LinkedHashMap<>();
        public final LinkedHashMap<String, String> labels = new LinkedHashMap<>();
    }

    Socket sock;
    Writer out;
    Thread reader;
    final DocumentBuilder db;

    /** device -> nom de propriété -> vecteur de nombres. */
    public final Map<String, Map<String, NumberVec>> numbers = Collections.synchronizedMap(new LinkedHashMap<>());
    public final Set<String> devices = Collections.synchronizedSet(new LinkedHashSet<>());
    public final Map<String, Boolean> connectedDevices = Collections.synchronizedMap(new HashMap<>());

    public Consumer<String> onDevice = d -> {};
    public Consumer<NumberVec> onNumber = n -> {};
    /** device, octets du BLOB (FITS) */
    public BiConsumer<String, byte[]> onBlob = (d, b) -> {};
    public Consumer<String> onMessage = m -> {};

    public IndiClient() {
        try {
            var f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            db = f.newDocumentBuilder();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    public synchronized void connect(String host, int port) throws IOException {
        close();
        sock = new Socket(host, port);
        sock.setSoTimeout(0);
        out = new OutputStreamWriter(sock.getOutputStream(), StandardCharsets.UTF_8);
        reader = new Thread(this::readLoop, "indi-reader");
        reader.setDaemon(true);
        reader.start();
        send("<getProperties version=\"1.7\"/>");
    }

    public boolean connected() { return sock != null && sock.isConnected() && !sock.isClosed(); }

    synchronized void send(String xml) throws IOException {
        if (out == null) throw new IOException("Non connecté");
        out.write(xml);
        out.write('\n');
        out.flush();
    }

    // --- commandes ---
    public void connectDevice(String dev) throws IOException {
        send("<newSwitchVector device=\"" + esc(dev) + "\" name=\"CONNECTION\">"
                + "<oneSwitch name=\"CONNECT\">On</oneSwitch></newSwitchVector>");
        send("<enableBLOB device=\"" + esc(dev) + "\">Also</enableBLOB>");
    }

    public void setNumber(String dev, String prop, Map<String, Double> elems) throws IOException {
        var sb = new StringBuilder("<newNumberVector device=\"" + esc(dev) + "\" name=\"" + esc(prop) + "\">");
        elems.forEach((k, v) -> sb.append("<oneNumber name=\"").append(esc(k)).append("\">").append(v).append("</oneNumber>"));
        sb.append("</newNumberVector>");
        send(sb.toString());
    }

    public void expose(String dev, double seconds) throws IOException {
        setNumber(dev, "CCD_EXPOSURE", Map.of("CCD_EXPOSURE_VALUE", seconds));
    }

    public void abort(String dev) throws IOException {
        send("<newSwitchVector device=\"" + esc(dev) + "\" name=\"CCD_ABORT_EXPOSURE\">"
                + "<oneSwitch name=\"ABORT\">On</oneSwitch></newSwitchVector>");
    }

    // --- lecture du flux ---
    void readLoop() {
        try (var in = new BufferedReader(new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))) {
            var buf = new StringBuilder();
            int depth = 0, c;
            boolean inTag = false;
            int tagStart = 0;
            while ((c = in.read()) >= 0) {
                buf.append((char) c);
                if (c == '<') { inTag = true; tagStart = buf.length() - 1; }
                else if (c == '>' && inTag) {
                    inTag = false;
                    String tag = buf.substring(tagStart);
                    if (tag.startsWith("<?")) { buf.setLength(0); continue; }
                    if (tag.startsWith("</")) depth--;
                    else if (!tag.endsWith("/>")) depth++;
                    if (depth == 0) {
                        String element = buf.toString().trim();
                        buf.setLength(0);
                        if (!element.isEmpty()) handle(element);
                    }
                }
                if (buf.length() > 64_000_000) buf.setLength(0);     // garde-fou
            }
        } catch (Exception e) {
            onMessage.accept("Connexion INDI perdue : " + e.getMessage());
        }
    }

    void handle(String xml) {
        try {
            Document doc;
            synchronized (db) { doc = db.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))); }
            Element root = doc.getDocumentElement();
            String kind = root.getTagName();
            String dev = root.getAttribute("device");
            if (!dev.isBlank() && devices.add(dev)) onDevice.accept(dev);

            switch (kind) {
                case "defNumberVector", "setNumberVector" -> {
                    var map = numbers.computeIfAbsent(dev, k -> Collections.synchronizedMap(new LinkedHashMap<>()));
                    String name = root.getAttribute("name");
                    var vec = map.computeIfAbsent(name, k -> new NumberVec());
                    vec.device = dev; vec.name = name;
                    if (kind.startsWith("def")) {
                        vec.label = attr(root, "label", name);
                        vec.perm = attr(root, "perm", "rw");
                    }
                    vec.state = attr(root, "state", vec.state);
                    NodeList ns = root.getElementsByTagName(kind.startsWith("def") ? "defNumber" : "oneNumber");
                    for (int i = 0; i < ns.getLength(); i++) {
                        Element e = (Element) ns.item(i);
                        String en = e.getAttribute("name");
                        try { vec.values.put(en, Double.parseDouble(e.getTextContent().trim())); } catch (Exception ignore) {}
                        if (kind.startsWith("def")) vec.labels.put(en, attr(e, "label", en));
                    }
                    onNumber.accept(vec);
                }
                case "defSwitchVector", "setSwitchVector" -> {
                    if ("CONNECTION".equals(root.getAttribute("name"))) {
                        NodeList ns = root.getElementsByTagName(kind.startsWith("def") ? "defSwitch" : "oneSwitch");
                        for (int i = 0; i < ns.getLength(); i++) {
                            Element e = (Element) ns.item(i);
                            if ("CONNECT".equals(e.getAttribute("name")))
                                connectedDevices.put(dev, e.getTextContent().trim().equalsIgnoreCase("On"));
                        }
                    }
                }
                case "setBLOBVector" -> {
                    NodeList ns = root.getElementsByTagName("oneBLOB");
                    for (int i = 0; i < ns.getLength(); i++) {
                        Element e = (Element) ns.item(i);
                        byte[] data = Base64.getMimeDecoder().decode(e.getTextContent());
                        onBlob.accept(dev, data);
                    }
                }
                case "message" -> onMessage.accept(dev + " : " + root.getAttribute("message"));
                default -> {}
            }
        } catch (Exception e) {
            onMessage.accept("Élément INDI illisible : " + e.getMessage());
        }
    }

    static String attr(Element e, String n, String def) { String v = e.getAttribute(n); return v.isBlank() ? def : v; }
    static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;"); }

    @Override public synchronized void close() {
        try { if (sock != null) sock.close(); } catch (IOException ignore) {}
        sock = null; out = null;
        numbers.clear(); devices.clear(); connectedDevices.clear();
    }
}
