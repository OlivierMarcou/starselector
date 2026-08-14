package com.astro.sony;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * Affiche le liveview avec un réticule central : sert à centrer un astre au télescope
 * (la mise au point reste manuelle en astro, on ne pilote donc pas l'autofocus).
 */
public final class PreviewPanel extends JPanel {

    private volatile BufferedImage frame;
    private boolean crosshair = true;
    private String placeholder = "Pas de visée";

    public PreviewPanel() { setBackground(Color.BLACK); }

    public void setFrame(BufferedImage img) { this.frame = img; repaint(); }

    public void clear() { this.frame = null; repaint(); }

    public void setCrosshair(boolean b) { crosshair = b; repaint(); }

    public void setPlaceholder(String s) { placeholder = s; repaint(); }

    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        var g2 = (Graphics2D) g;
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        BufferedImage img = frame;
        int w = getWidth(), h = getHeight();
        if (img != null) {
            double s = Math.min((double) w / img.getWidth(), (double) h / img.getHeight());
            int iw = (int) (img.getWidth() * s), ih = (int) (img.getHeight() * s);
            g2.drawImage(img, (w - iw) / 2, (h - ih) / 2, iw, ih, null);
        } else {
            g2.setColor(new Color(0x66, 0x70, 0x80));
            var fm = g2.getFontMetrics();
            g2.drawString(placeholder, (w - fm.stringWidth(placeholder)) / 2, h / 2);
        }

        if (crosshair) {
            g2.setColor(new Color(255, 60, 60, 180));
            int cx = w / 2, cy = h / 2, arm = Math.min(w, h) / 12;
            g2.drawLine(cx - arm, cy, cx - 6, cy);
            g2.drawLine(cx + 6, cy, cx + arm, cy);
            g2.drawLine(cx, cy - arm, cx, cy - 6);
            g2.drawLine(cx, cy + 6, cx, cy + arm);
            g2.drawOval(cx - arm / 2, cy - arm / 2, arm, arm);
        }
    }
}
