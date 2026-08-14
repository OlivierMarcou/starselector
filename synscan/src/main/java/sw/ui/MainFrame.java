package sw.ui;

import sw.proto.SynScan;
import sw.srv.RestServer;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

public class MainFrame extends JFrame {
    final SynScan sc = new SynScan();
    final RestServer rest = new RestServer(sc, this::log);

    final JComboBox<String> portCombo = new JComboBox<>();
    final JToggleButton connectBtn = new JToggleButton("Connecter");
    final JSpinner apiPort = new JSpinner(new SpinnerNumberModel(8080, 1024, 65535, 1));
    final JLabel modelLbl = v(), alignLbl = v(), posLbl = v(), timeLbl = v(), locLbl = v(), slewLbl = v();
    final JComboBox<String> trackCombo = new JComboBox<>(new String[]{"Arrêté", "Alt-Az", "Équatorial", "PEC (sidéral)"});
    final JTextField latField = new JTextField(7), lonField = new JTextField(7);
    final JTextField raField = new JTextField("0.0", 7), decField = new JTextField("0.0", 7);
    final JComboBox<Integer> rateCombo = new JComboBox<>(new Integer[]{1, 2, 3, 4, 5, 6, 7, 8, 9});
    final JLabel status = new JLabel(" Déconnecté");
    boolean updating;

    public MainFrame() {
        super("SynScan Pilot — Sky-Watcher");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(640, 560);
        setLocationRelativeTo(null);

        // --- Toolbar ---
        var tb = new JToolBar();
        tb.setFloatable(false);
        var refresh = new JButton("↻");
        refresh.addActionListener(e -> refreshPorts());
        connectBtn.addActionListener(e -> { if (connectBtn.isSelected()) connect(); else disconnect(); });
        tb.add(new JLabel(" Port ")); tb.add(refresh); tb.add(portCombo); tb.add(connectBtn);
        tb.addSeparator();
        tb.add(new JLabel(" API REST : port ")); tb.add(apiPort);

        // --- Panneau état ---
        var p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));
        var g = new GridBagConstraints();
        g.anchor = GridBagConstraints.WEST; g.insets = new Insets(4, 4, 4, 10); g.gridy = 0;

        row(p, g, "Monture", modelLbl);
        row(p, g, "Mise en station", alignLbl);
        row(p, g, "Position", posLbl);
        row(p, g, "Déplacement", slewLbl);

        trackCombo.addActionListener(e -> {
            if (updating || !sc.connected()) return;
            run(() -> { sc.tracking(trackCombo.getSelectedIndex()); log("Suivi : " + trackCombo.getSelectedItem()); });
        });
        row(p, g, "Suivi", trackCombo);

        var timeBtn = new JButton("Régler à l'heure PC");
        timeBtn.addActionListener(e -> run(() -> { sc.setTimeNow(); log("Heure réglée : " + sc.time()); }));
        row(p, g, "Heure télescope", flow(timeLbl, timeBtn));

        var locSend = new JButton("Envoyer");
        locSend.addActionListener(e -> run(() -> {
            sc.setLocation(Double.parseDouble(latField.getText().trim().replace(',', '.')),
                           Double.parseDouble(lonField.getText().trim().replace(',', '.')));
            log("Lieu envoyé");
        }));
        row(p, g, "Lieu (lat / lon)", flow(locLbl, new JLabel("→"), latField, lonField, locSend));

        // --- Pad de déplacement manuel ---
        var pad = new JPanel(new GridBagLayout());
        var pg = new GridBagConstraints();
        pg.gridx = 1; pg.gridy = 0; pad.add(slewBtn("▲", () -> sc.slewDec(rate()), () -> sc.slewDec(0)), pg);
        pg.gridx = 0; pg.gridy = 1; pad.add(slewBtn("◀", () -> sc.slewRa(rate()), () -> sc.slewRa(0)), pg);
        var stop = new JButton("■");
        stop.setForeground(new Color(220, 80, 80));
        stop.addActionListener(e -> run(() -> { sc.cancelGoto(); sc.slewRa(0); sc.slewDec(0); log("STOP"); }));
        pg.gridx = 1; pad.add(stop, pg);
        pg.gridx = 2; pad.add(slewBtn("▶", () -> sc.slewRa(-rate()), () -> sc.slewRa(0)), pg);
        pg.gridx = 1; pg.gridy = 2; pad.add(slewBtn("▼", () -> sc.slewDec(-rate()), () -> sc.slewDec(0)), pg);
        row(p, g, "Manuel (vitesse)", flow(pad, new JLabel(" Vitesse "), rateCombo));
        rateCombo.setSelectedItem(5);

        // --- GOTO / SYNC test ---
        var gotoBtn = new JButton("GOTO");
        gotoBtn.addActionListener(e -> run(() -> { sc.gotoRaDec(ra(), dec()); log("GOTO manuel"); }));
        var syncBtn = new JButton("SYNC");
        syncBtn.addActionListener(e -> run(() -> { sc.sync(ra(), dec()); log("SYNC manuel"); }));
        row(p, g, "RA / Dec (°)", flow(raField, decField, gotoBtn, syncBtn));

        var south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        south.add(status, BorderLayout.WEST);

        add(tb, BorderLayout.NORTH);
        add(p, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);

        new javax.swing.Timer(1000, e -> poll()).start();
        refreshPorts();
    }

    static JLabel v() { var l = new JLabel("—"); l.putClientProperty("FlatLaf.styleClass", "monospaced"); return l; }
    static JPanel flow(Component... cs) { var f = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0)); for (var c : cs) f.add(c); return f; }
    void row(JPanel p, GridBagConstraints g, String label, Component c) {
        g.gridx = 0; g.weightx = 0; p.add(new JLabel(label + " :"), g);
        g.gridx = 1; g.weightx = 1; p.add(c, g);
        g.gridy++;
    }

    int rate() { return (Integer) rateCombo.getSelectedItem(); }
    double ra() { return Double.parseDouble(raField.getText().trim().replace(',', '.')); }
    double dec() { return Double.parseDouble(decField.getText().trim().replace(',', '.')); }

    JButton slewBtn(String txt, Slew press, Slew release) {
        var b = new JButton(txt);
        b.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { run(press::go); }
            @Override public void mouseReleased(MouseEvent e) { run(release::go); }
        });
        return b;
    }

    interface Slew { void go() throws Exception; }

    void refreshPorts() {
        portCombo.removeAllItems();
        for (var s : SynScan.ports()) portCombo.addItem(s);
        if (portCombo.getItemCount() == 0) status.setText(" Aucun port série détecté");
    }

    void connect() {
        var port = (String) portCombo.getSelectedItem();
        if (port == null) { connectBtn.setSelected(false); return; }
        run(() -> {
            sc.connect(port);
            String m = sc.model(), ver = sc.version();
            rest.setName(m);
            rest.start((Integer) apiPort.getValue());
            SwingUtilities.invokeLater(() -> {
                modelLbl.setText(m + "  (raquette v" + ver + ")");
                connectBtn.setText("Déconnecter");
            });
            double[] loc = sc.location();
            SwingUtilities.invokeLater(() -> {
                locLbl.setText(String.format("%.4f / %.4f", loc[0], loc[1]));
                if (latField.getText().isBlank()) { latField.setText(String.format("%.4f", loc[0])); lonField.setText(String.format("%.4f", loc[1])); }
            });
            log("Connecté à " + m + " — API REST sur http://localhost:" + apiPort.getValue() + "/api");
        });
    }

    void disconnect() {
        rest.stop();
        sc.close();
        connectBtn.setText("Connecter");
        modelLbl.setText("—"); alignLbl.setText("—"); posLbl.setText("—"); slewLbl.setText("—");
        status.setText(" Déconnecté");
    }

    void poll() {
        if (!sc.connected()) return;
        run(() -> {
            double[] p = sc.raDec();
            boolean al = sc.aligned(), sl = sc.slewing();
            int trk = sc.tracking();
            char pier = sc.pierSide();
            String time = sc.time();
            SwingUtilities.invokeLater(() -> {
                posLbl.setText(raStr(p[0]) + "   " + decStr(p[1])
                        + String.format("   (%.4f° / %.4f°)", p[0], p[1])
                        + (pier == 'E' ? "   côté est" : pier == 'W' ? "   côté ouest" : ""));
                alignLbl.setText(al ? "✔ alignée" : "✘ non alignée — faire l'alignement sur la raquette");
                alignLbl.setForeground(al ? new Color(110, 200, 110) : new Color(230, 150, 80));
                slewLbl.setText(sl ? "GOTO en cours…" : "à l'arrêt / suivi");
                timeLbl.setText(time);
                updating = true; trackCombo.setSelectedIndex(Math.min(trk, 3)); updating = false;
            });
        });
    }

    /** Exécute une commande série hors EDT, erreurs dans la barre de statut. */
    void run(Slew job) {
        Thread.ofVirtual().start(() -> {
            try { job.go(); }
            catch (Exception ex) { log("Erreur : " + ex.getMessage()); }
        });
    }

    void log(String s) { SwingUtilities.invokeLater(() -> status.setText(" " + s)); }

    static String raStr(double raDeg) {
        double h = ((raDeg % 360) + 360) % 360 / 15;
        int hh = (int) h, mm = (int) ((h - hh) * 60);
        double ss = ((h - hh) * 60 - mm) * 60;
        return String.format("%02dh%02dm%04.1fs", hh, mm, ss);
    }

    static String decStr(double d) {
        char sg = d < 0 ? '-' : '+'; d = Math.abs(d);
        int dd = (int) d, mm = (int) ((d - dd) * 60);
        double ss = ((d - dd) * 60 - mm) * 60;
        return String.format("%c%02d°%02d'%04.1f\"", sg, dd, mm, ss);
    }
}
