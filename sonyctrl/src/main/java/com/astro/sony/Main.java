package com.astro.sony;

import com.formdev.flatlaf.FlatDarkLaf;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

/**
 * Contrôleur d'appareils photo pour l'astrophotographie.
 * Boîtiers gérés : Sony A7S (WiFi), Canon EOS 550D et 350D (USB via gphoto2).
 * La mise au point reste manuelle (usage au télescope) ; l'application pilote
 * la visée, l'ISO, le temps de pose et le déclenchement.
 */
public final class Main {

    private static CameraTransport cam;
    private static PreviewPanel preview;
    private static JComboBox<String> isoBox;
    private static ExposureControl expo;
    private static JLabel status;
    private static JComboBox<String> modelBox;
    private static JButton connectBtn, captureBtn, liveBtn;
    private static JTextField dirField, apiField;
    private static JCheckBox sendChk;
    private static final ApiClient api = new ApiClient();
    private static volatile BufferedImage lastFrame;

    public static void main(String[] args) {
        FlatDarkLaf.setup();
        SwingUtilities.invokeLater(Main::build);
    }

    private static void build() {
        var f = new JFrame("Contrôleur photo — astrophotographie");
        f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        f.setSize(1180, 780);
        f.setLocationRelativeTo(null);

        preview = new PreviewPanel();
        status = new JLabel(" Prêt");

        f.add(sidebar(), BorderLayout.WEST);
        f.add(preview, BorderLayout.CENTER);
        var south = new JPanel(new BorderLayout());
        south.setBorder(new EmptyBorder(3, 8, 3, 8));
        south.add(status, BorderLayout.WEST);
        f.add(south, BorderLayout.SOUTH);

        f.setVisible(true);
    }

    private static JPanel sidebar() {
        var p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(new EmptyBorder(12, 12, 12, 12));
        p.setPreferredSize(new Dimension(300, 0));

        modelBox = new JComboBox<>(new String[]{
                "Sony A7S (WiFi)", "Canon EOS 550D (USB)", "Canon EOS 350D (USB)"});
        modelBox.setAlignmentX(Component.LEFT_ALIGNMENT);

        connectBtn = new JButton("Connecter");
        connectBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        connectBtn.addActionListener(e -> { if (cam == null) connect(); else disconnect(); });

        isoBox = new JComboBox<>();
        isoBox.setEnabled(false);
        isoBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        isoBox.addActionListener(e -> {
            var v = (String) isoBox.getSelectedItem();
            if (cam != null && v != null) run("ISO " + v, () -> cam.setIso(v));
        });

        expo = new ExposureControl();
        expo.setEnabled(false);
        expo.setOnChange(v -> { if (cam != null) run("Pose " + v, () -> cam.setShutter(v)); });

        liveBtn = new JButton("Démarrer la visée");
        liveBtn.setEnabled(false);
        liveBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        liveBtn.addActionListener(e -> toggleLive());

        captureBtn = new JButton("Déclencher");
        captureBtn.setEnabled(false);
        captureBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        captureBtn.addActionListener(e -> capture());

        dirField = new JTextField(System.getProperty("user.home") + "/captures");
        dirField.setMaximumSize(new Dimension(300, 26));
        dirField.setAlignmentX(Component.LEFT_ALIGNMENT);

        apiField = new JTextField(api.base);
        apiField.setMaximumSize(new Dimension(300, 26));
        apiField.setAlignmentX(Component.LEFT_ALIGNMENT);

        sendChk = new JCheckBox("Envoyer preview à SkyHub", true);
        sendChk.setAlignmentX(Component.LEFT_ALIGNMENT);

        var cross = new JCheckBox("Réticule de centrage", true);
        cross.setAlignmentX(Component.LEFT_ALIGNMENT);
        cross.addActionListener(e -> preview.setCrosshair(cross.isSelected()));

        p.add(section("Boîtier"));
        p.add(modelBox); p.add(gap()); p.add(connectBtn);
        p.add(bigGap()); p.add(section("Exposition"));
        p.add(label("ISO")); p.add(isoBox);
        p.add(gap()); p.add(expo);
        p.add(bigGap()); p.add(section("Visée"));
        p.add(liveBtn); p.add(gap()); p.add(cross);
        p.add(bigGap()); p.add(section("Capture"));
        p.add(captureBtn);
        p.add(gap()); p.add(label("Dossier")); p.add(dirField);
        p.add(bigGap()); p.add(section("SkyHub"));
        p.add(label("API")); p.add(apiField); p.add(gap()); p.add(sendChk);
        p.add(Box.createVerticalGlue());
        return p;
    }

    private static void connect() {
        int i = modelBox.getSelectedIndex();
        cam = switch (i) {
            case 1 -> new GPhoto2Transport(GPhoto2Transport.Model.CANON_550D);
            case 2 -> new GPhoto2Transport(GPhoto2Transport.Model.CANON_350D);
            default -> new SonyWifiTransport();
        };
        var c = cam;
        setStatus(" Connexion à " + c.name() + "…");
        new Thread(() -> {
            try {
                c.connect();
                var isos = c.isoValues();
                var shutters = c.shutterValues();
                SwingUtilities.invokeLater(() -> {
                    isoBox.removeAllItems();
                    for (String s : isos) isoBox.addItem(s);
                    isoBox.setEnabled(!isos.isEmpty());
                    expo.setCandidates(shutters);
                    expo.setEnabled(true);
                    captureBtn.setEnabled(true);
                    connectBtn.setText("Déconnecter");
                    modelBox.setEnabled(false);
                    if (c.supportsLiveview()) {
                        liveBtn.setEnabled(true);
                        liveBtn.setToolTipText(null);
                        preview.setPlaceholder("Visée arrêtée");
                    } else {
                        liveBtn.setEnabled(false);
                        liveBtn.setToolTipText("Ce boîtier ne dispose pas de la visée écran (limite matérielle).");
                        preview.setPlaceholder("Visée non disponible sur " + c.name());
                    }
                    setStatus(" " + c.name() + " connecté");
                });
            } catch (Exception ex) {
                cam = null;
                setStatus(" Erreur : " + ex.getMessage());
            }
        }).start();
    }

    private static void disconnect() {
        var c = cam;
        cam = null;
        if (c != null) c.disconnect();
        preview.clear();
        isoBox.setEnabled(false);
        expo.setEnabled(false);
        captureBtn.setEnabled(false);
        liveBtn.setEnabled(false);
        liveBtn.setText("Démarrer la visée");
        connectBtn.setText("Connecter");
        modelBox.setEnabled(true);
        setStatus(" Déconnecté");
    }

    private static void toggleLive() {
        var c = cam;
        if (c == null) return;
        if (liveBtn.getText().startsWith("Démarrer")) {
            run("Visée…", () -> c.startLiveview(img -> {
                lastFrame = img;
                preview.setFrame(img);
            }));
            liveBtn.setText("Arrêter la visée");
        } else {
            c.stopLiveview();
            liveBtn.setText("Démarrer la visée");
            preview.clear();
        }
    }

    private static void capture() {
        var c = cam;
        if (c == null) return;
        captureBtn.setEnabled(false);
        setStatus(" Pose en cours…");
        new Thread(() -> {
            try {
                Path file = c.capture(Path.of(dirField.getText().trim()));
                setStatus(file == null ? " Pose terminée" : " Enregistré : " + file.getFileName());
                if (sendChk.isSelected()) sendPreview(c, file);
            } catch (Exception ex) {
                setStatus(" Erreur : " + ex.getMessage());
            } finally {
                SwingUtilities.invokeLater(() -> captureBtn.setEnabled(true));
            }
        }).start();
    }

    /** Envoie à SkyHub la photo capturée si elle est lisible, sinon la dernière trame de visée. */
    private static void sendPreview(CameraTransport c, Path file) {
        BufferedImage img = null;
        if (file != null) {
            try { img = ImageIO.read(file.toFile()); } catch (Exception ignore) {}
        }
        if (img == null) img = lastFrame;      // RAW illisible par ImageIO : on envoie la visée
        if (img == null) return;

        api.base = apiField.getText().trim();
        long expUs = (long) (expo.seconds() * 1_000_000);
        int iso = 0;
        try { iso = Integer.parseInt(String.valueOf(isoBox.getSelectedItem()).trim()); } catch (Exception ignore) {}
        String name = (file != null ? file.getFileName().toString() : "shot_" + System.currentTimeMillis() + ".jpg");
        String camId = c.name().replace(' ', '_');
        api.postPreview(name, c.name(), camId, "imagerie", expUs, iso, img,
                ok -> setStatus(ok ? " Preview envoyé à SkyHub : " + name
                                   : " Preview non envoyé (SkyHub injoignable)"));
    }

    private static void run(String msg, ThrowingRunnable job) {
        setStatus(" " + msg);
        new Thread(() -> {
            try { job.run(); }
            catch (Exception ex) { setStatus(" Erreur : " + ex.getMessage()); }
        }).start();
    }

    interface ThrowingRunnable { void run() throws Exception; }

    private static void setStatus(String s) { SwingUtilities.invokeLater(() -> status.setText(s)); }

    private static JComponent section(String t) {
        var l = new JLabel(t.toUpperCase());
        l.setFont(l.getFont().deriveFont(Font.BOLD, 10f));
        l.setForeground(new Color(0x8a, 0x96, 0xa8));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(new EmptyBorder(0, 0, 6, 0));
        return l;
    }

    private static JComponent label(String t) {
        var l = new JLabel(t);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private static Component gap() { return Box.createVerticalStrut(6); }
    private static Component bigGap() { return Box.createVerticalStrut(16); }
}
