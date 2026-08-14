package iop.ui;

import iop.proto.IOptron;
import iop.srv.RestServer;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

public class MainFrame extends JFrame {
    final IOptron io = new IOptron();
    final RestServer rest = new RestServer(io, this::log);

    final JComboBox<String> portCombo = new JComboBox<>();
    final JComboBox<Integer> baudCombo = new JComboBox<>(new Integer[]{115200, 9600});
    final JToggleButton connectBtn = new JToggleButton("Connecter");
    final JSpinner apiPort = new JSpinner(new SpinnerNumberModel(8080, 1024, 65535, 1));
    final JLabel modelLbl = v(), stateLbl = v(), posLbl = v(), timeLbl = v(), locLbl = v(), gpsLbl = v();
    final JComboBox<String> trackCombo = new JComboBox<>(new String[]{"Arrêté", "Sidéral", "Lunaire", "Solaire", "King"});
    final JTextField latField = new JTextField(7), lonField = new JTextField(7);
    final JTextField raField = new JTextField("0.0", 7), decField = new JTextField("0.0", 7);
    final JComboBox<Integer> rateCombo = new JComboBox<>(new Integer[]{1, 2, 3, 4, 5, 6, 7, 8, 9});
    final JLabel status = new JLabel(" Déconnecté");
    boolean updating;

    public MainFrame() {
        super("iOptron Pilot — CEM40");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(680, 600);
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
        row(p, g, "État", stateLbl);
        row(p, g, "GPS", gpsLbl);
        row(p, g, "Position", posLbl);

        trackCombo.addActionListener(e -> {
            if (updating || !io.connected()) return;
            int i = trackCombo.getSelectedIndex();
            run(() -> {
                if (i == 0) io.track(false);
                else { io.trackRate(i - 1); io.track(true); }
                log("Suivi : " + trackCombo.getItemAt(i));
            });
        });
        row(p, g, "Suivi", trackCombo);

        var timeBtn = new JButton("Régler à l'heure PC");
        timeBtn.addActionListener(e -> run(() -> { io.setTimeNow(); log("Heure réglée : " + io.time()); }));
        row(p, g, "Heure monture", flow(timeLbl, timeBtn));

        var locSend = new JButton("Envoyer");
        locSend.addActionListener(e -> run(() -> {
            io.setLocation(Double.parseDouble(latField.getText().trim().replace(',', '.')),
                           Double.parseDouble(lonField.getText().trim().replace(',', '.')));
            log("Lieu envoyé");
        }));
        row(p, g, "Lieu (lat / lon)", flow(locLbl, new JLabel("→"), latField, lonField, locSend));

        // --- park / zéro ---
        var parkBtn = new JButton("Parquer");
        parkBtn.addActionListener(e -> run(() -> { io.park(); log("Monture parquée"); }));
        var unparkBtn = new JButton("Déparquer");
        unparkBtn.addActionListener(e -> run(() -> { io.unpark(); log("Monture déparquée"); }));
        var zeroBtn = new JButton("Position zéro");
        zeroBtn.addActionListener(e -> run(() -> { io.gotoZero(); log("Retour position zéro…"); }));
        row(p, g, "Parc", flow(parkBtn, unparkBtn, zeroBtn));

        // --- pad manuel ---
        var pad = new JPanel(new GridBagLayout());
        var pg = new GridBagConstraints();
        pg.gridx = 1; pg.gridy = 0; pad.add(slewBtn("▲", io::moveN, io::stopNS), pg);
        pg.gridx = 0; pg.gridy = 1; pad.add(slewBtn("◀", io::moveE, io::stopEW), pg);
        var stop = new JButton("■");
        stop.setForeground(new Color(220, 80, 80));
        stop.addActionListener(e -> run(() -> { io.stopSlew(); io.stopNS(); io.stopEW(); log("STOP"); }));
        pg.gridx = 1; pad.add(stop, pg);
        pg.gridx = 2; pad.add(slewBtn("▶", io::moveW, io::stopEW), pg);
        pg.gridx = 1; pg.gridy = 2; pad.add(slewBtn("▼", io::moveS, io::stopNS), pg);
        rateCombo.setSelectedItem(5);
        rateCombo.addActionListener(e -> { if (io.connected()) run(() -> io.arrowRate((Integer) rateCombo.getSelectedItem())); });
        row(p, g, "Manuel", flow(pad, new JLabel(" Vitesse "), rateCombo));

        // --- GOTO / SYNC test ---
        var gotoBtn = new JButton("GOTO");
        gotoBtn.addActionListener(e -> run(() -> { io.gotoRaDec(ra(), dec()); log("GOTO manuel"); }));
        var syncBtn = new JButton("SYNC");
        syncBtn.addActionListener(e -> run(() -> { io.sync(ra(), dec()); log("SYNC manuel"); }));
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

    static JLabel v() { var l = new JLabel("—"); return l; }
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
        for (var s : IOptron.ports()) portCombo.addItem(s);
        if (portCombo.getItemCount() == 0) status.setText(" Aucun port série détecté");
    }

    void connect() {
        var port = (String) portCombo.getSelectedItem();
        if (port == null) { connectBtn.setSelected(false); return; }
        run(() -> {
            io.connect(port, (Integer) baudCombo.getSelectedItem());
            String m = io.model(), fw = io.firmware();
            rest.setName(m);
            rest.start((Integer) apiPort.getValue());
            io.status();
            SwingUtilities.invokeLater(() -> {
                modelLbl.setText(m + "  (firmware " + fw + ")");
                connectBtn.setText("Déconnecter");
                locLbl.setText(String.format("%.4f / %.4f", io.latDeg, io.lonDeg));
                if (latField.getText().isBlank()) {
                    latField.setText(String.format("%.4f", io.latDeg));
                    lonField.setText(String.format("%.4f", io.lonDeg));
                }
            });
            log("Connecté à " + m + " — API REST sur http://localhost:" + apiPort.getValue() + "/api");
        });
    }

    void disconnect() {
        rest.stop();
        io.close();
        connectBtn.setText("Connecter");
        modelLbl.setText("—"); stateLbl.setText("—"); posLbl.setText("—"); gpsLbl.setText("—");
        status.setText(" Déconnecté");
    }

    void poll() {
        if (!io.connected()) return;
        run(() -> {
            io.status();
            double[] p = io.raDec();
            String time = io.time();
            SwingUtilities.invokeLater(() -> {
                posLbl.setText(raStr(p[0]) + "   " + decStr(p[1])
                        + String.format("   (%.4f° / %.4f°)", p[0], p[1])
                        + (p[2] == 0 ? "   côté est" : p[2] == 1 ? "   côté ouest" : ""));
                stateLbl.setText(IOptron.SYS_STATUS[Math.clamp(io.sysStatus, 0, 7)]);
                stateLbl.setForeground(io.parked() ? new Color(230, 150, 80)
                        : io.tracking() ? new Color(110, 200, 110) : UIManager.getColor("Label.foreground"));
                gpsLbl.setText(io.gps == 2 ? "✔ fix GPS" : io.gps == 1 ? "GPS sans fix" : "pas de GPS (heure via PC/raquette)");
                timeLbl.setText(time);
                locLbl.setText(String.format("%.4f / %.4f", io.latDeg, io.lonDeg));
                updating = true;
                trackCombo.setSelectedIndex(io.tracking() ? Math.min(io.trackRate, 3) + 1 : 0);
                updating = false;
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
