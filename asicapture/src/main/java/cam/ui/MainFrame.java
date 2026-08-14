package cam.ui;

import cam.asi.Camera;
import cam.img.Debayer;
import cam.img.Fits;
import cam.net.ApiClient;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

public class MainFrame extends JFrame {
    Camera cam;
    volatile BufferedImage preview;
    volatile Thread loopThread;
    final ApiClient api = new ApiClient();

    final JComboBox<String> combo = new JComboBox<>();
    final JTextField expField = new JTextField("1.0", 5);
    final JSpinner gainSp = new JSpinner(new SpinnerNumberModel(100, 0, 600, 10));
    final JSpinner offSp = new JSpinner(new SpinnerNumberModel(30, 0, 200, 5));
    final JButton captureBtn = new JButton("Capturer");
    final JToggleButton loopBtn = new JToggleButton("Boucle");
    final JTextField dirField = new JTextField(System.getProperty("user.home") + "/captures", 16);
    final JTextField apiField = new JTextField(api.base, 16);
    final JCheckBox sendChk = new JCheckBox("Envoyer preview", true);
    final JComboBox<String> roleCombo = new JComboBox<>(new String[]{"imagerie", "guidage"});
    final JCheckBox coolChk = new JCheckBox("Refroidir");
    final JSpinner tempSp = new JSpinner(new SpinnerNumberModel(-10, -40, 30, 1));
    final JLabel status = new JLabel(" Prêt");
    final JLabel tempLbl = new JLabel("");
    List<Camera> cams = List.of();

    public MainFrame() {
        super("ASI Capture");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1100, 760);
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

        var tb = new JToolBar();
        tb.setFloatable(false);
        var refresh = new JButton("↻");
        refresh.addActionListener(e -> refresh());
        combo.addActionListener(e -> selectCam());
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
        coolChk.addActionListener(e -> applyCooling());
        tempSp.addChangeListener(e -> applyCooling());

        tb.add(refresh); tb.add(combo);
        tb.addSeparator();
        tb.add(new JLabel(" Expo (s) ")); tb.add(expField);
        tb.add(new JLabel(" Gain ")); tb.add(gainSp);
        tb.add(new JLabel(" Offset ")); tb.add(offSp);
        tb.addSeparator();
        tb.add(captureBtn); tb.add(loopBtn);
        tb.addSeparator();
        tb.add(new JLabel(" Dossier ")); tb.add(dirField); tb.add(dirBtn);
        tb.addSeparator();
        tb.add(new JLabel(" API ")); tb.add(apiField); tb.add(sendChk);
        tb.add(new JLabel(" Rôle ")); tb.add(roleCombo);
        tb.addSeparator();
        tb.add(coolChk); tb.add(tempSp); tb.add(new JLabel("°C"));

        var south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        south.add(status, BorderLayout.WEST);
        south.add(tempLbl, BorderLayout.EAST);

        add(tb, BorderLayout.NORTH);
        add(view, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);

        new javax.swing.Timer(5000, e -> {
            if (cam != null) tempLbl.setText(String.format("Capteur : %.1f °C ", cam.temperature()));
        }).start();
        new javax.swing.Timer(800, e -> view.repaint()).start();

        SwingUtilities.invokeLater(this::refresh);
    }

    void refresh() {
        try {
            cams = Camera.list();
        } catch (Throwable t) {
            status.setText(" SDK ZWO introuvable : installer libASICamera2 (voir README)");
            return;
        }
        combo.removeAllItems();
        for (var c : cams) combo.addItem(c.name + " (" + c.width + "x" + c.height + (c.color ? ", " + c.bayer : ", mono") + ")");
        status.setText(cams.isEmpty() ? " Aucune caméra détectée" : " " + cams.size() + " caméra(s)");
    }

    void selectCam() {
        int i = combo.getSelectedIndex();
        if (i < 0 || i >= cams.size()) return;
        try {
            if (cam != null) cam.close();
            cam = cams.get(i);
            cam.open();
            coolChk.setEnabled(cam.cooler);
            tempSp.setEnabled(cam.cooler);
            status.setText(" " + cam.name + " prête");
        } catch (Exception ex) {
            cam = null;
            status.setText(" Erreur : " + ex.getMessage());
        }
    }

    void applyCooling() {
        if (cam != null && cam.cooler) cam.cool(coolChk.isSelected(), (Integer) tempSp.getValue());
    }

    boolean captureOnce() {
        var c = cam;
        if (c == null) { st(" Aucune caméra sélectionnée"); return false; }
        try {
            double expS = Double.parseDouble(expField.getText().trim().replace(',', '.'));
            long expUs = Math.max(32, (long) (expS * 1_000_000));
            int gain = (Integer) gainSp.getValue(), off = (Integer) offSp.getValue();
            SwingUtilities.invokeLater(() -> captureBtn.setEnabled(false));
            st(String.format(" Pose %.1fs (gain %d)…", expS, gain));

            short[] px = c.capture(expUs, gain, off);

            var dir = Path.of(dirField.getText().trim());
            Files.createDirectories(dir);
            String name = c.name.replace(' ', '_') + "_"
                    + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".fits";
            Fits.save(dir.resolve(name), px, c.width, c.height, c.name, expS, gain, off, c.bayer);

            preview = Debayer.preview(px, c.width, c.height, c.bayer);
            st(" Enregistré : " + name);

            if (sendChk.isSelected()) {
                api.base = apiField.getText().trim();
                String camId = c.name + "#" + c.id;          // distingue deux caméras de même modèle
                String role = (String) roleCombo.getSelectedItem();
                api.postPreview(name, c.name, camId, role, expUs, gain, off, preview, ok ->
                        st(ok ? " Enregistré + preview envoyé : " + name
                              : " Enregistré : " + name + " (envoi preview échoué)"));
            }
            return true;
        } catch (InterruptedException e) {
            st(" Pose interrompue");
            return false;
        } catch (Exception ex) {
            st(" Erreur : " + ex.getMessage());
            return false;
        } finally {
            SwingUtilities.invokeLater(() -> captureBtn.setEnabled(true));
        }
    }

    void st(String s) { SwingUtilities.invokeLater(() -> status.setText(s)); }
}
