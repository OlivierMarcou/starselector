package sky.ui;

import sky.Target;
import sky.net.TelescopeClient;
import static sky.astro.Astro.*;

import javax.swing.*;
import java.awt.*;

public class MainFrame extends JFrame {

    public MainFrame() {
        super("Star Selector");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1280, 820);
        setLocationRelativeTo(null);

        var sky = new SkyPanel();
        var tel = new TelescopeClient();
        sky.tel = tel;

        // --- Toolbar ---
        var tb = new JToolBar();
        tb.setFloatable(false);
        tb.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        var search = new JTextField(14);
        search.putClientProperty("JTextField.placeholderText", "M31, NGC 7000, Mars…");
        var status = new JLabel(" Chargement des catalogues…");

        search.addActionListener(e -> {
            String q = search.getText().trim();
            if (q.isEmpty()) return;
            Target t = sky.find(q);
            if (t != null) sky.centerOn(t);
            else status.setText(" Introuvable : " + q);
        });

        var bGrid = toggle("Grille", true, v -> { sky.showGrid = v; sky.repaint(); });
        var bConst = toggle("Constellations", true, v -> { sky.showConst = v; sky.repaint(); });
        var bDso = toggle("NGC/IC", true, v -> { sky.showDso = v; sky.repaint(); });
        var bLab = toggle("Étiquettes", true, v -> { sky.showLabels = v; sky.repaint(); });

        var magSlider = new JSlider(60, 160, 65);
        magSlider.setPreferredSize(new Dimension(120, 24));
        magSlider.setMaximumSize(new Dimension(120, 24));
        var magLbl = new JLabel("Mag 6.5");
        magSlider.addChangeListener(e -> {
            double v = magSlider.getValue() / 10.0;
            sky.magLim = v;
            magLbl.setText(String.format("Mag %.1f", v));
            sky.repaint();
        });

        var apiField = new JTextField(tel.base, 18);
        apiField.addActionListener(e -> tel.base = apiField.getText().trim());

        var selLbl = new JLabel(" —");
        var gotoBtn = new JButton("GOTO ➜");
        gotoBtn.setEnabled(false);
        gotoBtn.addActionListener(e -> {
            Target s = sky.selection();
            if (s == null) return;
            tel.base = apiField.getText().trim();
            status.setText(" GOTO " + s.name + "…");
            tel.gotoTarget(s.raDeg, s.decDeg, s.name, ok ->
                SwingUtilities.invokeLater(() ->
                    status.setText(ok ? " GOTO envoyé : " + s.name : " Échec GOTO (service injoignable)")));
        });

        var syncBtn = new JButton("SYNC");
        syncBtn.setEnabled(false);
        syncBtn.setToolTipText("Le télescope pointe en réalité sur l'objet sélectionné (corrige sans casser l'alignement)");
        syncBtn.addActionListener(e -> {
            Target s = sky.selection();
            if (s == null) return;
            tel.base = apiField.getText().trim();
            status.setText(" SYNC " + s.name + "…");
            tel.syncTarget(s.raDeg, s.decDeg, s.name, ok ->
                SwingUtilities.invokeLater(() ->
                    status.setText(ok ? " SYNC effectué : " + s.name : " Échec SYNC (service injoignable)")));
        });

        tb.add(new JLabel(" Recherche "));
        tb.add(search);
        tb.addSeparator();
        tb.add(bGrid); tb.add(bConst); tb.add(bDso); tb.add(bLab);
        tb.addSeparator();
        tb.add(magLbl); tb.add(Box.createHorizontalStrut(4)); tb.add(magSlider);
        tb.addSeparator();
        tb.add(new JLabel(" API "));
        tb.add(apiField);
        tb.add(Box.createHorizontalStrut(4));
        tb.add(gotoBtn);
        tb.add(syncBtn);

        // --- Barre de statut ---
        var telLbl = new JLabel("🔭 déconnecté ");
        var south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        south.add(status, BorderLayout.WEST);
        south.add(selLbl, BorderLayout.CENTER);
        south.add(telLbl, BorderLayout.EAST);

        // --- Câblage ---
        sky.info = s -> status.setText(" " + s);
        sky.selListener = t -> {
            gotoBtn.setEnabled(t != null);
            syncBtn.setEnabled(t != null);
            selLbl.setText(t == null ? " —"
                : "  Sélection : " + t.name + "   " + raStr(t.raDeg) + "  " + decStr(t.decDeg));
        };
        tel.start(t -> SwingUtilities.invokeLater(() -> {
            telLbl.setText(t.connected && t.pos != null
                ? "🔭 " + raStr(t.pos[0]) + "  " + decStr(t.pos[1]) + " "
                : "🔭 déconnecté ");
            sky.repaint();
        }));

        add(tb, BorderLayout.NORTH);
        add(sky, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);
    }

    private static JToggleButton toggle(String txt, boolean sel, java.util.function.Consumer<Boolean> on) {
        var b = new JToggleButton(txt, sel);
        b.addActionListener(e -> on.accept(b.isSelected()));
        return b;
    }
}
