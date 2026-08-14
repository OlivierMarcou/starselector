package lx.ui;

import lx.proto.LX200;
import lx.srv.RestServer;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

public class MainFrame extends JFrame {
    final LX200 lx = new LX200();
    final RestServer rest = new RestServer(lx, this::log);

    final JComboBox<String> portCombo = new JComboBox<>();
    final JComboBox<Integer> baudCombo = new JComboBox<>(new Integer[]{9600, 19200, 57600, 115200});
    final JToggleButton connectBtn = new JToggleButton("Connecter");
    final JSpinner apiPort = new JSpinner(new SpinnerNumberModel(8080, 1024, 65535, 1));
    final JLabel modelLbl = v(), modeLbl = v(), alignLbl = v(), posLbl = v(), timeLbl = v(), locLbl = v(), slewLbl = v();
    final JComboBox<String> trackCombo = new JComboBox<>(new String[]{"Sidéral", "Lunaire", "Arrêté (terrestre)"});
    final JComboBox<String> rateCombo = new JComboBox<>(new String[]{"Guide", "Centrage", "Recherche", "Max"});
    final JTextField latField = new JTextField(7), lonField = new JTextField(7);
    final JTextField raField = new JTextField("0.0", 7), decField = new JTextField("0.0", 7);
    final JLabel status = new JLabel(" Déconnecté");
    boolean updating;

    public MainFrame() {
        super("LX200 Pilot — Meade");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(680, 580);
        setLocationRelativeTo(null);

        var tb = new JToolBar();
        tb.setFloatable(false);
        var refresh = new JButton("↻");
        refresh.addActionListener(e -> refreshPorts());
        connectBtn.addActionListener(e -> { if (connectBtn.isSelected()) connect(); else disconnect(); });
        tb.add(new JLabel(" Port ")); tb.add(refresh); tb.add(portCombo); tb.add(baudCombo); tb.add(connectBtn);
        tb.addSeparator();
        tb.add(new JLabel(" API REST : port ")); tb.add(apiPort);

        var p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));
        var g = new GridBagConstraints();
        g.anchor = GridBagConstraints.WEST; g.insets = new Insets(4, 4, 4, 10); g.gridy = 0;

        row(p, g, "Monture", modelLbl);
        row(p, g, "Mode", modeLbl);
        row(p, g, "Alignement / suivi", alignLbl);
        row(p, g, "Position", posLbl);
        row(p, g, "Déplacement", slewLbl);

        trackCombo.addActionListener(e -> {
            if (updating || !lx.connected()) return;
            int i = trackCombo.getSelectedIndex();
            run(() -> {
                switch (i) {
                    case 0 -> lx.trackSidereal();
                    case 1 -> lx.trackLunar();
                    default -> lx.trackOff();
                }
                log("Suivi : " + trackCombo.getItemAt(i));
            });
        });
        row(p, g, "Suivi", trackCombo);

        var timeBtn = new JButton("Régler à l'heure PC");
        timeBtn.addActionListener(e -> run(() -> { lx.setTimeNow(); log("Heure réglée : " + lx.time()); }));
        row(p, g, "Heure monture", flow(timeLbl, timeBtn));

        var locRead = new JButton("Lire");
        locRead.addActionListener(e -> run(() -> {
            double[] l = lx.location();
            SwingUtilities.invokeLater(() -> {
                locLbl.setText(String.format("%.4f / %.4f", l[0], l[1]));
                latField.setText(String.format("%.4f", l[0]));
                lonField.setText(String.format("%.4f", l[1]));
            });
        }));
        var locSend = new JButton("Envoyer");
        locSend.addActionListener(e -> run(() -> {
            lx.setLocation(Double.parseDouble(latField.getText().trim().replace(',', '.')),
                           Double.parseDouble(lonField.getText().trim().replace(',', '.')));
            log("Lieu envoyé (longitude est convertie en ouest LX200)");
        }));
        row(p, g, "Lieu (lat / lon est)", flow(locLbl, locRead, new JLabel("→"), latField, lonField, locSend));

        // --- pad manuel ---
        var pad = new JPanel(new GridBagLayout());
        var pg = new GridBagConstraints();
        pg.gridx = 1; pg.gridy = 0; pad.add(slewBtn("▲", lx::moveN, lx::stopN), pg);
        pg.gridx = 0; pg.gridy = 1; pad.add(slewBtn("◀", lx::moveE, lx::stopE), pg);
        var stop = new JButton("■");
        stop.setForeground(new Color(220, 80, 80));
        stop.addActionListener(e -> run(() -> { lx.stop(); log("STOP"); }));
        pg.gridx = 1; pad.add(stop, pg);
        pg.gridx = 2; pad.add(slewBtn("▶", lx::moveW, lx::stopW), pg);
        pg.gridx = 1; pg.gridy = 2; pad.add(slewBtn("▼", lx::moveS, lx::stopS), pg);
        rateCombo.setSelectedIndex(1);
        rateCombo.addActionListener(e -> {
            if (lx.connected()) run(() -> lx.rate("GCMS".charAt(rateCombo.getSelectedIndex())));
        });
        row(p, g, "Manuel", flow(pad, new JLabel(" Vitesse "), rateCombo));

        // --- GOTO / SYNC test ---
        var gotoBtn = new JButton("GOTO");
        gotoBtn.addActionListener(e -> run(() -> { lx.gotoRaDec(ra(), dec()); log("GOTO manuel"); }));
        var syncBtn = new JButton("SYNC");
        syncBtn.addActionListener(e -> run(() -> { lx.sync(ra(), dec()); log("SYNC manuel"); }));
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

    static JLabel v() { return new JLabel("—"); }
    static JPanel flow(Component... cs) { var f = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0)); for (var c : cs) f.add(c); return f; }
    void row(JPanel p, GridBagConstraints g, String label, Component c) {
        g.gridx = 0; g.weightx = 0; p.add(new JLabel(label + " :"), g);
        g.gridx = 1; g.weightx = 1; p.add(c, g);
        g.gridy++;
    }

    double ra() { return Double.parseDouble(raField.getText().trim().replace(',', '.')); }
    double dec() { return Double.parseDouble(decField.getText().trim().replace(',', '.')); }

    JButton slewBtn(String txt, Job press, Job release) {
        var b = new JButton(txt);
        b.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { run(press); }
            @Override public void mouseReleased(MouseEvent e) { run(release); }
        });
        return b;
    }

    interface Job { void go() throws Exception; }

    void refreshPorts() {
        portCombo.removeAllItems();
        for (var s : LX200.ports()) portCombo.addItem(s);
        if (portCombo.getItemCount() == 0) status.setText(" Aucun port série détecté");
    }

    void connect() {
        var port = (String) portCombo.getSelectedItem();
        if (port == null) { connectBtn.setSelected(false); return; }
        run(() -> {
            lx.connect(port, (Integer) baudCombo.getSelectedItem());
            String m = lx.product();
            rest.setName(m);
            rest.start((Integer) apiPort.getValue());
            SwingUtilities.invokeLater(() -> {
                modelLbl.setText(m);
                connectBtn.setText("Déconnecter");
            });
            double[] l = lx.location();
            SwingUtilities.invokeLater(() -> {
                locLbl.setText(String.format("%.4f / %.4f", l[0], l[1]));
                if (latField.getText().isBlank()) {
                    latField.setText(String.format("%.4f", l[0]));
                    lonField.setText(String.format("%.4f", l[1]));
                }
            });
            log("Connecté à " + m + " — API REST sur http://localhost:" + apiPort.getValue() + "/api");
        });
    }

    void disconnect() {
        rest.stop();
        lx.close();
        connectBtn.setText("Connecter");
        modelLbl.setText("—"); modeLbl.setText("—"); alignLbl.setText("—"); posLbl.setText("—"); slewLbl.setText("—");
        status.setText(" Déconnecté");
    }

    void poll() {
        if (!lx.connected()) return;
        run(() -> {
            lx.readStatus();
            double[] p = lx.raDec();
            boolean sl = lx.slewing();
            String time = lx.time();
            SwingUtilities.invokeLater(() -> {
                posLbl.setText(raStr(p[0]) + "   " + decStr(p[1]) + String.format("   (%.4f° / %.4f°)", p[0], p[1]));
                modeLbl.setText(switch (lx.mountMode) {
                    case 'A' -> "Alt-azimutal"; case 'P', 'G' -> "Polaire / allemand";
                    case 'L' -> "Terrestre"; default -> "?"; });
                alignLbl.setText(Boolean.TRUE.equals(lx.hasGW)
                        ? (lx.gwAligned ? "✔ alignée" : "✘ non alignée — faire l'alignement sur la raquette")
                          + (lx.gwTracking ? ", suivi actif" : ", suivi arrêté")
                        : "non communiqué (LX200 classique)");
                alignLbl.setForeground(!Boolean.TRUE.equals(lx.hasGW) || lx.gwAligned
                        ? new Color(110, 200, 110) : new Color(230, 150, 80));
                slewLbl.setText(sl ? "GOTO en cours…" : "à l'arrêt / suivi");
                timeLbl.setText(time);
            });
        });
    }

    void run(Job job) {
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
