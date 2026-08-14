package cam.ui;

import cam.atik.Atik;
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
import java.util.List;

public class MainFrame extends JFrame {
    Atik cam;
    volatile BufferedImage preview;
    final ApiClient api = new ApiClient();
    List<Atik> cams = List.of();

    final JComboBox<String> combo = new JComboBox<>();
    final JTextField expField = new JTextField("10.0", 5);
    final JComboBox<String> binCombo = new JComboBox<>(new String[]{"1x1", "2x2", "3x3", "4x4"});
    final JButton captureBtn = new JButton("Capturer");
    final JToggleButton loopBtn = new JToggleButton("Boucle");
    final JTextField dirField = new JTextField(System.getProperty("user.home") + "/captures", 14);
    final JTextField apiField = new JTextField(api.base, 14);
    final JCheckBox sendChk = new JCheckBox("Envoyer preview", true);
    final JCheckBox coolChk = new JCheckBox("Refroidir");
    final JSpinner tempSp = new JSpinner(new SpinnerNumberModel(-10.0, -40.0, 30.0, 1.0));
    final JLabel status = new JLabel(" Prêt");
    final JLabel tempLbl = new JLabel("");
    volatile Thread loopThread;

    public MainFrame() {
        super("Atik Capture — 314L+ et autres Atik");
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
        tempSp.addChangeListener(e -> { if (coolChk.isSelected()) applyCooling(); });

        tb.add(refresh); tb.add(combo);
        tb.addSeparator();
        tb.add(new JLabel(" Expo (s) ")); tb.add(expField);
        tb.add(new JLabel(" Bin ")); tb.add(binCombo);
        tb.add(captureBtn); tb.add(loopBtn);
        tb.addSeparator();
        tb.add(new JLabel(" Dossier ")); tb.add(dirField); tb.add(dirBtn);
        tb.addSeparator();
        tb.add(new JLabel(" API ")); tb.add(apiField); tb.add(sendChk);
        tb.addSeparator();
        tb.add(coolChk); tb.add(tempSp); tb.add(new JLabel("°C"));

        var south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        south.add(status, BorderLayout.WEST);
        south.add(tempLbl, BorderLayout.EAST);

        add(tb, BorderLayout.NORTH);
        add(view, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);

        new javax.swing.Timer(800, e -> view.repaint()).start();
        new javax.swing.Timer(5000, e -> {
            var c = cam;
            if (c != null) {
                Double t = c.temperature();
                if (t != null) tempLbl.setText(String.format("CCD : %.1f °C ", t));
            }
        }).start();

        SwingUtilities.invokeLater(this::refresh);
    }

    void refresh() {
        try {
            cams = Atik.list();
        } catch (Throwable t) {
            status.setText(" SDK Atik introuvable : installer libatikcameras (voir README)");
            return;
        }
        combo.removeAllItems();
        for (var c : cams) combo.addItem(c.name);
        status.setText(cams.isEmpty() ? " Aucune caméra Atik détectée" : " " + cams.size() + " caméra(s)");
    }

    void selectCam() {
        int i = combo.getSelectedIndex();
        if (i < 0 || i >= cams.size()) return;
        new Thread(() -> {
            try {
                if (cam != null) cam.close();
                var c = cams.get(i);
                c.open();
                cam = c;
                SwingUtilities.invokeLater(() -> {
                    coolChk.setEnabled(c.cooling);
                    tempSp.setEnabled(c.cooling);
                });
                st(" " + c.model + " — " + c.width + "x" + c.height
                        + String.format(" (pixels %.2fx%.2f µm)", c.pixelX, c.pixelY)
                        + (c.cooling ? ", refroidie" : ""));
            } catch (Throwable ex) {
                cam = null;
                st(" Erreur : " + ex.getMessage());
            }
        }).start();
    }

    void applyCooling() {
        var c = cam;
        if (c != null && c.cooling) {
            c.cool(coolChk.isSelected(), (Double) tempSp.getValue());
            st(coolChk.isSelected()
                    ? String.format(" Consigne froid : %.0f °C", (Double) tempSp.getValue())
                    : " Réchauffement progressif du CCD…");
        }
    }

    boolean captureOnce() {
        var c = cam;
        if (c == null) { st(" Aucune caméra sélectionnée"); return false; }
        try {
            double expS = Double.parseDouble(expField.getText().trim().replace(',', '.'));
            int bin = binCombo.getSelectedIndex() + 1;
            SwingUtilities.invokeLater(() -> captureBtn.setEnabled(false));
            st(String.format(" Pose %.1fs (bin %dx%d)…", expS, bin, bin));

            int[] dims = new int[2];
            short[] px = c.capture(expS, bin, dims);

            var dir = Path.of(dirField.getText().trim());
            Files.createDirectories(dir);
            String name = c.model.replaceAll("[^A-Za-z0-9+_-]", "_") + "_"
                    + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".fits";
            Fits.save(dir.resolve(name), px, dims[0], dims[1], c.model, expS, 0, 0, null);

            preview = Preview.mono(px, dims[0], dims[1]);
            st(" Enregistré : " + name + " (" + dims[0] + "x" + dims[1] + ")");

            if (sendChk.isSelected()) {
                api.base = apiField.getText().trim();
                api.postPreview(name, c.model, (long) (expS * 1_000_000), 0, 0, preview, ok ->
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

    void st(String s) { SwingUtilities.invokeLater(() -> status.setText(" " + s.trim())); }
}
