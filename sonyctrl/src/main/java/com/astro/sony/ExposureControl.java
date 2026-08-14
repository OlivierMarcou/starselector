package com.astro.sony;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * Contrôle du temps de pose façon ASICap (ZWO) :
 *  - une combo de plage qui choisit l'unité et les bornes (µs / ms / s),
 *  - un slider logarithmique continu à l'intérieur de cette plage,
 *  - une saisie libre pour une valeur exacte,
 *  - un affichage de la durée choisie et du cran réel le plus proche que le boîtier acceptera.
 */
public final class ExposureControl extends JPanel {

    private record Range(String label, double minSec, double maxSec, String unit, double factor) {}

    private static final Range[] RANGES = {
            new Range("µs (1 µs – 10 ms)", 1e-6, 1e-2, "µs", 1e6),
            new Range("ms (1 ms – 1 s)", 1e-3, 1.0, "ms", 1e3),
            new Range("s (0,1 s – 600 s)", 0.1, 600.0, "s", 1.0)
    };
    private static final int TICKS = 1000;

    private final JComboBox<String> rangeBox = new JComboBox<>();
    private final JSlider slider = new JSlider(0, TICKS, TICKS / 2);
    private final JTextField field = new JTextField(8);
    private final JLabel readout = new JLabel(" ");

    /** Crans réels proposés par le boîtier (ex. "1/250", "30\""). */
    private List<String> candidates = List.of();
    private Consumer<String> onChange = v -> {};
    private boolean updating;

    public ExposureControl() {
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(new TitledBorder("Temps de pose"));
        setAlignmentX(LEFT_ALIGNMENT);

        for (Range r : RANGES) rangeBox.addItem(r.label);
        rangeBox.setSelectedIndex(2);   // secondes par défaut (astro)
        rangeBox.setAlignmentX(LEFT_ALIGNMENT);
        rangeBox.addActionListener(e -> { if (!updating) { syncFieldFromSlider(); fire(); } });

        slider.setAlignmentX(LEFT_ALIGNMENT);
        slider.addChangeListener(e -> {
            if (updating) return;
            syncFieldFromSlider();
            if (!slider.getValueIsAdjusting()) fire();
        });

        field.setMaximumSize(new Dimension(120, 26));
        field.setAlignmentX(LEFT_ALIGNMENT);
        field.addActionListener(e -> {
            if (updating) return;
            try {
                double v = Double.parseDouble(field.getText().trim().replace(',', '.'));
                setSeconds(v / range().factor());
                fire();
            } catch (NumberFormatException ignore) { syncFieldFromSlider(); }
        });

        readout.setAlignmentX(LEFT_ALIGNMENT);
        readout.setFont(readout.getFont().deriveFont(Font.PLAIN, 11f));

        add(rangeBox);
        add(Box.createVerticalStrut(4));
        add(slider);
        var row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.add(field);
        row.add(new JLabel("→"));
        row.add(readout);
        add(row);

        syncFieldFromSlider();
    }

    private Range range() { return RANGES[Math.max(0, rangeBox.getSelectedIndex())]; }

    /** Position du slider -> durée en secondes (échelle logarithmique). */
    public double seconds() {
        Range r = range();
        double t = slider.getValue() / (double) TICKS;
        return r.minSec() * Math.pow(r.maxSec() / r.minSec(), t);
    }

    /** Place le slider sur la durée demandée (en secondes), en ajustant la plage si besoin. */
    public void setSeconds(double sec) {
        updating = true;
        try {
            Range r = range();
            if (sec < r.minSec() || sec > r.maxSec()) {
                for (int i = 0; i < RANGES.length; i++)
                    if (sec >= RANGES[i].minSec() && sec <= RANGES[i].maxSec()) { rangeBox.setSelectedIndex(i); break; }
                r = range();
            }
            sec = Math.max(r.minSec(), Math.min(r.maxSec(), sec));
            double t = Math.log(sec / r.minSec()) / Math.log(r.maxSec() / r.minSec());
            slider.setValue((int) Math.round(t * TICKS));
        } finally { updating = false; }
        syncFieldFromSlider();
    }

    private void syncFieldFromSlider() {
        updating = true;
        try {
            Range r = range();
            double sec = seconds();
            double shown = sec * r.factor();
            field.setText(String.format(shown >= 100 ? "%.0f" : "%.3f", shown));
            String near = nearestCandidate(sec);
            readout.setText(String.format("%s %s%s", field.getText(), r.unit(),
                    near == null ? "" : "   (boîtier : " + near + ")"));
        } finally { updating = false; }
    }

    /** Cran du boîtier le plus proche de la durée demandée. */
    public String nearestCandidate(double sec) {
        String best = null;
        double bestDiff = Double.MAX_VALUE;
        for (String c : candidates) {
            double s = GPhoto2Transport.parseSeconds(c);
            if (s <= 0) continue;
            double d = Math.abs(Math.log(s) - Math.log(Math.max(1e-9, sec)));
            if (d < bestDiff) { bestDiff = d; best = c; }
        }
        return best;
    }

    public void setCandidates(List<String> values) {
        this.candidates = values == null ? List.of() : values;
        syncFieldFromSlider();
    }

    public void setOnChange(Consumer<String> c) { this.onChange = c == null ? v -> {} : c; }

    /** Notifie avec le cran boîtier le plus proche (c'est lui qui sera réellement appliqué). */
    private void fire() {
        String v = nearestCandidate(seconds());
        if (v != null) onChange.accept(v);
    }

    @Override public void setEnabled(boolean b) {
        super.setEnabled(b);
        rangeBox.setEnabled(b); slider.setEnabled(b); field.setEnabled(b);
    }
}
