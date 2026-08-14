package cam.ui;

import cam.img.FitsImage;
import cam.indi.IndiClient;
import cam.net.ApiClient;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MainFrame extends JFrame {
    final IndiClient indi = new IndiClient();
    final ApiClient api = new ApiClient();

    volatile BufferedImage preview;
    volatile boolean waitingBlob;

    final JTextField hostField = new JTextField("localhost", 9);
    final JSpinner portSp = new JSpinner(new SpinnerNumberModel(7624, 1, 65535, 1));
    final JToggleButton connectBtn = new JToggleButton("Connecter");
    final JComboBox<String> devCombo = new JComboBox<>();
    final JTextField expField = new JTextField("1.0", 5);
    final JButton captureBtn = new JButton("Capturer");
    final JToggleButton loopBtn = new JToggleButton("Boucle");
    final JTextField dirField = new JTextField(System.getProperty("user.home") + "/captures", 14);
    final JTextField apiField = new JTextField(api.base, 14);
    final JCheckBox sendChk = new JCheckBox("Envoyer preview", true);
    final JLabel status = new JLabel(" Déconnecté — lancer : indiserver indi_inovaplx_ccd");
    final PropsModel propsModel = new PropsModel();

    public MainFrame() {
        super("iNova Capture — client INDI");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1200, 780);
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

        // --- table des propriétés INDI (gain, niveau de noir, etc.) ---
        var propsTable = new JTable(propsModel);
        propsTable.setRowHeight(22);
        var side = new JScrollPane(propsTable);
        side.setPreferredSize(new Dimension(330, 100));
        side.setBorder(BorderFactory.createTitledBorder("Réglages caméra (INDI)"));

        // --- toolbar ---
        var tb = new JToolBar();
        tb.setFloatable(false);
        connectBtn.addActionListener(e -> { if (connectBtn.isSelected()) connect(); else disconnect(); });
        devCombo.addActionListener(e -> selectDevice());
        captureBtn.addActionListener(e -> capture());
        loopBtn.addActionListener(e -> { if (loopBtn.isSelected() && !waitingBlob) capture(); });
        var dirBtn = new JButton("…");
        dirBtn.addActionListener(e -> {
            var fc = new JFileChooser(dirField.getText());
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
                dirField.setText(fc.getSelectedFile().getAbsolutePath());
        });

        tb.add(new JLabel(" INDI ")); tb.add(hostField); tb.add(portSp); tb.add(connectBtn);
        tb.addSeparator();
        tb.add(new JLabel(" Caméra ")); tb.add(devCombo);
        tb.addSeparator();
        tb.add(new JLabel(" Expo (s) ")); tb.add(expField);
        tb.add(captureBtn); tb.add(loopBtn);
        tb.addSeparator();
        tb.add(new JLabel(" Dossier ")); tb.add(dirField); tb.add(dirBtn);
        tb.addSeparator();
        tb.add(new JLabel(" API ")); tb.add(apiField); tb.add(sendChk);

        var south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        south.add(status, BorderLayout.WEST);

        add(tb, BorderLayout.NORTH);
        add(view, BorderLayout.CENTER);
        add(side, BorderLayout.EAST);
        add(south, BorderLayout.SOUTH);

        new javax.swing.Timer(800, e -> view.repaint()).start();

        // --- callbacks INDI ---
        indi.onDevice = d -> SwingUtilities.invokeLater(() -> {
            devCombo.addItem(d);
            if (devCombo.getItemCount() == 1) devCombo.setSelectedIndex(0);
        });
        indi.onMessage = m -> st(" " + m);
        indi.onNumber = n -> SwingUtilities.invokeLater(propsModel::refresh);
        indi.onBlob = this::blobReceived;
    }

    void connect() {
        new Thread(() -> {
            try {
                devCombo.removeAllItems();
                indi.connect(hostField.getText().trim(), (Integer) portSp.getValue());
                SwingUtilities.invokeLater(() -> connectBtn.setText("Déconnecter"));
                st(" Connecté — découverte des caméras…");
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> connectBtn.setSelected(false));
                st(" Erreur : " + ex.getMessage() + " — indiserver lancé ?");
            }
        }).start();
    }

    void disconnect() {
        indi.close();
        devCombo.removeAllItems();
        propsModel.refresh();
        connectBtn.setText("Connecter");
        st(" Déconnecté");
    }

    String device() { return (String) devCombo.getSelectedItem(); }

    void selectDevice() {
        String d = device();
        if (d == null) return;
        new Thread(() -> {
            try {
                indi.connectDevice(d);
                st(" " + d + " : connexion de la caméra…");
            } catch (Exception ex) { st(" Erreur : " + ex.getMessage()); }
        }).start();
        propsModel.refresh();
    }

    void capture() {
        String d = device();
        if (d == null) { st(" Aucune caméra"); return; }
        try {
            double exp = Double.parseDouble(expField.getText().trim().replace(',', '.'));
            waitingBlob = true;
            captureBtn.setEnabled(false);
            indi.expose(d, exp);
            st(String.format(" Pose %.2fs…", exp));
        } catch (Exception ex) {
            waitingBlob = false;
            captureBtn.setEnabled(true);
            st(" Erreur : " + ex.getMessage());
        }
    }

    void blobReceived(String dev, byte[] fits) {
        waitingBlob = false;
        Thread.ofVirtual().start(() -> {
            try {
                var dir = Path.of(dirField.getText().trim());
                Files.createDirectories(dir);
                String name = dev.replaceAll("[^A-Za-z0-9_-]", "_") + "_"
                        + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".fits";
                Files.write(dir.resolve(name), fits);

                var img = FitsImage.parse(fits);
                preview = img.preview();
                st(" Enregistré : " + name + " (" + img.width + "x" + img.height
                        + (img.bayer != null ? ", " + img.bayer : ", mono") + ")");

                if (sendChk.isSelected()) {
                    api.base = apiField.getText().trim();
                    long expUs = (long) (img.exptime * 1_000_000);
                    api.postPreview(name, dev, expUs, gain(dev), 0, preview, ok ->
                            st(ok ? " Enregistré + preview envoyé : " + name
                                  : " Enregistré : " + name + " (envoi preview échoué)"));
                }
            } catch (Exception ex) {
                st(" Erreur traitement image : " + ex.getMessage());
            } finally {
                SwingUtilities.invokeLater(() -> {
                    captureBtn.setEnabled(true);
                    if (loopBtn.isSelected()) capture();
                });
            }
        });
    }

    /** Meilleur effort : première propriété numérique contenant GAIN. */
    int gain(String dev) {
        var m = indi.numbers.get(dev);
        if (m == null) return 0;
        for (var v : m.values())
            if (v.name.toUpperCase().contains("GAIN"))
                for (double d : v.values.values()) return (int) d;
        return 0;
    }

    void st(String s) { SwingUtilities.invokeLater(() -> status.setText(s)); }

    /** Table éditable de toutes les propriétés numériques rw du device (sauf l'exposition). */
    class PropsModel extends AbstractTableModel {
        record Row(IndiClient.NumberVec vec, String elem) {}
        List<Row> rows = new ArrayList<>();

        void refresh() {
            rows = new ArrayList<>();
            var m = indi.numbers.get(device());
            if (m != null)
                synchronized (m) {
                    for (var v : m.values()) {
                        if ("CCD_EXPOSURE".equals(v.name) || "ro".equals(v.perm)) continue;
                        for (String e : v.values.keySet()) rows.add(new Row(v, e));
                    }
                }
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return 2; }
        @Override public String getColumnName(int c) { return c == 0 ? "Propriété" : "Valeur"; }
        @Override public boolean isCellEditable(int r, int c) { return c == 1; }

        @Override public Object getValueAt(int r, int c) {
            var row = rows.get(r);
            if (c == 0) {
                String pl = row.vec.label == null ? row.vec.name : row.vec.label;
                String el = row.vec.labels.getOrDefault(row.elem, row.elem);
                return row.vec.values.size() > 1 ? pl + " / " + el : pl;
            }
            return row.vec.values.get(row.elem);
        }

        @Override public void setValueAt(Object val, int r, int c) {
            var row = rows.get(r);
            try {
                double d = Double.parseDouble(String.valueOf(val).trim().replace(',', '.'));
                indi.setNumber(row.vec.device, row.vec.name, Map.of(row.elem, d));
                st(" " + getValueAt(r, 0) + " = " + d);
            } catch (Exception ex) { st(" Erreur : " + ex.getMessage()); }
        }
    }
}
