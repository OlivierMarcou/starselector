package cam.ui;

import cam.eth.EthernAude;
import cam.img.Fits;
import cam.img.Preview;
import cam.net.ApiClient;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class MainFrame extends JFrame {
    EthernAude eth;
    volatile BufferedImage preview;
    final ApiClient api = new ApiClient();

    final JComboBox<String> ipCombo = new JComboBox<>();
    final JButton scanBtn = new JButton("🔍 Détecter");
    final JComboBox<String> speedCombo = new JComboBox<>(new String[]{"10 µs/px (sûr)", "5 µs/px (rapide)"});
    final JCheckBox invertChk = new JCheckBox("Obturateur inversé");
    final JToggleButton connectBtn = new JToggleButton("Connecter");
    final JTextField expField = new JTextField("10.0", 5);
    final JComboBox<String> binCombo = new JComboBox<>(new String[]{"1x1", "2x2", "3x3", "4x4"});
    final JComboBox<String> shutterCombo = new JComboBox<>(new String[]{"Ouvert (image)", "Fermé (dark)"});
    final JButton captureBtn = new JButton("Capturer");
    final JToggleButton loopBtn = new JToggleButton("Boucle");
    final JTextField dirField = new JTextField(System.getProperty("user.home") + "/captures", 13);
    final JTextField apiField = new JTextField(api.base, 13);
    final JCheckBox sendChk = new JCheckBox("Envoyer preview", true);
    final JLabel status = new JLabel(" Déconnecté — détecter ou saisir l'IP de l'EthernAude");
    final JLabel tempLbl = new JLabel("");
    volatile Thread loopThread;

    public MainFrame() {
        super("Audine Capture — EthernAude");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1150, 760);
        setLocationRelativeTo(null);

        var view = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                var img = preview;
                if (img == null) return;
                double s = Math.min((double) getWidth() / img.getWidth(), (double) getHeight() / img.getHeight());
                int w = (int) (img.getWidth() * s), h = (int) (img.getHeight() * s);
                ((Graphics2D) g).setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(img, (getWidth() - w) / 2, (getHeight() - h) / 2, w, h, null);
            }
        };
        view.setBackground(Color.BLACK);

        ipCombo.setEditable(true);
        ipCombo.setPrototypeDisplayValue("192.168.255.255 — EthernAude / Audine KAF-1602E");

        scanBtn.addActionListener(e -> scan());
        connectBtn.addActionListener(e -> { if (connectBtn.isSelected()) connect(); else disconnect(); });
        captureBtn.addActionListener(e -> new Thread(this::captureOnce).start());
        loopBtn.addActionListener(e -> {
            if (loopBtn.isSelected()) {
                loopThread = new Thread(() -> { while (loopBtn.isSelected() && captureOnce()) ; });
                loopThread.start();
            }
        });
        var dirBtn = new JButton("…");
        dirBtn.addActionListener(e -> {
            var fc = new JFileChooser(dirField.getText());
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
                dirField.setText(fc.getSelectedFile().getAbsolutePath());
        });

        var tb = new JToolBar();
        tb.setFloatable(false);
        tb.add(scanBtn); tb.add(ipCombo);
        tb.add(speedCombo); tb.add(invertChk); tb.add(connectBtn);
        tb.addSeparator();
        tb.add(new JLabel(" Expo (s) ")); tb.add(expField);
        tb.add(new JLabel(" Bin ")); tb.add(binCombo);
        tb.add(shutterCombo);
        tb.add(captureBtn); tb.add(loopBtn);
        tb.addSeparator();
        tb.add(new JLabel(" Dossier ")); tb.add(dirField); tb.add(dirBtn);
        tb.addSeparator();
        tb.add(new JLabel(" API ")); tb.add(apiField); tb.add(sendChk);

        var south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        south.add(status, BorderLayout.WEST);
        south.add(tempLbl, BorderLayout.EAST);

        add(tb, BorderLayout.NORTH);
        add(view, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);

        new javax.swing.Timer(800, e -> view.repaint()).start();
        new javax.swing.Timer(10000, e -> {
            var c = eth;
            if (c != null && c.tempRegul) {
                Double t = c.temperature();
                if (t != null) tempLbl.setText(String.format("CCD : %.1f °C ", t));
            }
        }).start();
    }

    void scan() {
        scanBtn.setEnabled(false);
        new Thread(() -> {
            try {
                var found = EthernAude.scan(this::st);
                SwingUtilities.invokeLater(() -> {
                    ipCombo.removeAllItems();
                    for (var f : found) ipCombo.addItem(f.ip());
                    st(found.isEmpty() ? " Aucune EthernAude trouvée (vérifier alimentation / câble croisé ou switch)"
                            : " Trouvée : " + found.get(0).ip() + " — " + found.get(0).name());
                });
            } catch (Throwable t) {
                st(" Erreur détection : " + (t.getMessage() == null ? "CCD_Driver.so introuvable (voir README)" : t.getMessage()));
            } finally {
                SwingUtilities.invokeLater(() -> scanBtn.setEnabled(true));
            }
        }).start();
    }

    void connect() {
        String ip = String.valueOf(ipCombo.getEditor().getItem()).trim();
        if (ip.isEmpty()) { connectBtn.setSelected(false); st(" Saisir ou détecter une IP"); return; }
        new Thread(() -> {
            try {
                var e = new EthernAude();
                e.open(ip, speedCombo.getSelectedIndex() == 1 ? 0 : 4, invertChk.isSelected());
                eth = e;
                SwingUtilities.invokeLater(() -> connectBtn.setText("Déconnecter"));
                st(" " + e.systemName + " — " + e.ccdName + " " + e.width + "x" + e.height + " (" + e.bits + " bits)");
            } catch (Throwable t) {
                SwingUtilities.invokeLater(() -> connectBtn.setSelected(false));
                st(" Erreur : " + (t.getMessage() == null ? "CCD_Driver.so introuvable (voir README)" : t.getMessage()));
            }
        }).start();
    }

    void disconnect() {
        var e = eth;
        eth = null;
        if (e != null) e.close();
        connectBtn.setText("Connecter");
        tempLbl.setText("");
        st(" Déconnecté");
    }

    boolean captureOnce() {
        var c = eth;
        if (c == null) { st(" Non connecté"); return false; }
        try {
            double expS = Double.parseDouble(expField.getText().trim().replace(',', '.'));
            int bin = binCombo.getSelectedIndex() + 1;
            boolean open = shutterCombo.getSelectedIndex() == 0;
            SwingUtilities.invokeLater(() -> captureBtn.setEnabled(false));

            st(String.format(" Pose %.1fs (bin %dx%d%s)…", expS, bin, bin, open ? "" : ", dark"));
            c.startExposure(expS, bin, open);
            long end = System.currentTimeMillis() + (long) (expS * 1000) + 30_000;
            while (!c.exposureDone()) {
                if (System.currentTimeMillis() > end) throw new RuntimeException("timeout fin de pose");
                Thread.sleep(Math.max(100, (long) (expS * 20)));
            }

            st(" Lecture du CCD…");
            short[] px = c.readout(bin);
            int w = c.width / bin, h = c.height / bin;

            var dir = Path.of(dirField.getText().trim());
            Files.createDirectories(dir);
            String name = "Audine_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".fits";
            Fits.save(dir.resolve(name), px, w, h, c.systemName + " " + c.ccdName, expS, 0, 0, null);

            preview = Preview.mono(px, w, h);
            st(" Enregistré : " + name + " (" + w + "x" + h + ")");

            if (sendChk.isSelected()) {
                api.base = apiField.getText().trim();
                api.postPreview(name, c.ccdName, (long) (expS * 1_000_000), 0, 0, preview, ok ->
                        st(ok ? " Enregistré + preview envoyé : " + name
                              : " Enregistré : " + name + " (envoi preview échoué)"));
            }
            return true;
        } catch (InterruptedException e) {
            var c2 = eth;
            if (c2 != null) c2.abort();
            st(" Pose interrompue");
            return false;
        } catch (Exception ex) {
            st(" Erreur : " + ex.getMessage());
            return false;
        } finally {
            SwingUtilities.invokeLater(() -> captureBtn.setEnabled(true));
        }
    }

    void st(String s) { SwingUtilities.invokeLater(() -> status.setText(" " + s.trim())); }
}
