package demo.sky;

import demo.cam.PreviewSender;
import demo.cam.StarField;
import demo.mount.FakeMount;
import demo.mount.MountServer;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

public class MainFrame extends JFrame {
    final FakeMount mount = new FakeMount();
    final MountServer mountServer = new MountServer(mount, this::log);
    final PreviewSender sender = new PreviewSender();

    final JSpinner mountPort = new JSpinner(new SpinnerNumberModel(8081, 1024, 65535, 1));
    final JToggleButton mountBtn = new JToggleButton("Démarrer la monture démo");
    final JTextField apiField = new JTextField(sender.base, 16);
    final JTextField expField = new JTextField("5.0", 4);
    final JCheckBox autoChk = new JCheckBox("Pose auto toutes les");
    final JSpinner autoSec = new JSpinner(new SpinnerNumberModel(15, 3, 600, 1));
    final JButton shootBtn = new JButton("Capturer maintenant");
    final JLabel posLbl = new JLabel("—");
    final JLabel status = new JLabel(" Prêt — démarrez la monture puis pointez depuis Star Selector");
    long seed = System.currentTimeMillis();

    public MainFrame() {
        super("Sky Demo — caméra & monture virtuelles");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(900, 680);
        setLocationRelativeTo(null);

        var view = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                var img = StarField.render(mount.ra, mount.dec, getWidth(), Math.max(1, getHeight()), 3, seed);
                g.drawImage(img, 0, 0, null);
                g.setColor(new Color(255, 80, 80));
                g.drawLine(getWidth() / 2 - 12, getHeight() / 2, getWidth() / 2 + 12, getHeight() / 2);
                g.drawLine(getWidth() / 2, getHeight() / 2 - 12, getWidth() / 2, getHeight() / 2 + 12);
            }
        };
        view.setBackground(Color.BLACK);

        var tb = new JToolBar();
        tb.setFloatable(false);
        mountBtn.addActionListener(e -> toggleMount());
        tb.add(new JLabel(" Monture : port ")); tb.add(mountPort); tb.add(mountBtn);
        tb.addSeparator();
        tb.add(posLbl);

        var cam = new JToolBar();
        cam.setFloatable(false);
        shootBtn.addActionListener(e -> shoot());
        cam.add(new JLabel(" SkyHub ")); cam.add(apiField);
        cam.addSeparator();
        cam.add(new JLabel(" Expo (s) ")); cam.add(expField);
        cam.add(shootBtn);
        cam.addSeparator();
        cam.add(autoChk); cam.add(autoSec); cam.add(new JLabel(" s"));

        var top = new JPanel(new GridLayout(2, 1));
        top.add(tb); top.add(cam);

        var south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        south.add(status, BorderLayout.WEST);

        add(top, BorderLayout.NORTH);
        add(view, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);

        // rafraîchit l'aperçu + la position affichée
        new javax.swing.Timer(100, e -> {
            posLbl.setText(String.format("  Position : RA %.3f°  Dec %.3f°   %s",
                    mount.ra, mount.dec, mount.slewing ? "⟳ pointage…" : mount.tracking ? "suivi" : "suivi arrêté"));
            view.repaint();
        }).start();

        // pose automatique
        var autoTimer = new javax.swing.Timer(1000, null);
        autoTimer.addActionListener(e -> {
            if (autoChk.isSelected() && !mount.slewing
                    && System.currentTimeMillis() - lastShot > (Integer) autoSec.getValue() * 1000L)
                shoot();
        });
        autoTimer.start();
    }

    void toggleMount() {
        try {
            if (mountBtn.isSelected()) {
                mountServer.start((Integer) mountPort.getValue());
                mountBtn.setText("Arrêter la monture démo");
                log(" Monture démo active sur http://localhost:" + mountPort.getValue()
                        + "/api  — pointez Star Selector (ou SkyHub) vers ce port");
            } else {
                mountServer.stop();
                mountBtn.setText("Démarrer la monture démo");
                log(" Monture démo arrêtée");
            }
        } catch (Exception ex) {
            mountBtn.setSelected(false);
            log(" Erreur : " + ex.getMessage());
        }
    }

    volatile long lastShot;

    void shoot() {
        lastShot = System.currentTimeMillis();
        double exp;
        try { exp = Double.parseDouble(expField.getText().trim().replace(',', '.')); }
        catch (Exception e) { exp = 5; }
        seed++;                                              // chaque pose a son bruit
        sender.base = apiField.getText().trim();
        String stamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));

        // caméra d'imagerie : grand champ à la position de la monture
        BufferedImage main = StarField.render(mount.ra, mount.dec, 1024, 768, exp, seed);
        sender.send("IMG_" + stamp + ".fits", "Caméra démo (imagerie)", "demo-imageur", "imagerie",
                (long) (exp * 1_000_000), main, ok -> {});

        // caméra de guidage : petit champ décalé, pose courte, étoile-guide centrée
        BufferedImage guide = StarField.render(mount.ra + 0.4, mount.dec + 0.3, 320, 240, 1.5, seed * 7 + 1);
        sender.send("GUIDE_" + stamp + ".fits", "Caméra démo (guidage)", "demo-guide", "guidage",
                1_500_000L, guide, ok -> {});

        status.setText(String.format(" Poses envoyées (imagerie %.1fs + guidage) à RA %.2f° / Dec %.2f°", exp, mount.ra, mount.dec));
    }

    void log(String s) { SwingUtilities.invokeLater(() -> status.setText(s)); }
}
