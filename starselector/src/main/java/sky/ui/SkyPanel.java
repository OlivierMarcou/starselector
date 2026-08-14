package sky.ui;

import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2;
import com.jogamp.opengl.GLAutoDrawable;
import com.jogamp.opengl.GLCapabilities;
import com.jogamp.opengl.GLEventListener;
import com.jogamp.opengl.GLProfile;
import com.jogamp.opengl.awt.GLJPanel;
import com.jogamp.opengl.util.awt.TextRenderer;
import sky.Target;
import sky.astro.Astro;
import sky.astro.SolarSystem;
import sky.catalog.Catalogs;
import sky.catalog.GaiaTiles;
import sky.net.TelescopeClient;

import java.awt.Font;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static sky.astro.Astro.*;

public class SkyPanel extends GLJPanel implements GLEventListener {
    public final Catalogs cat = new Catalogs();
    public final GaiaTiles gaia = new GaiaTiles();
    public final SolarSystem sol = new SolarSystem(Catalogs.DIR, this::repaint);
    public TelescopeClient tel;

    public volatile boolean showGrid = true, showConst = true, showDso = true, showLabels = true;
    public volatile double magLim = 6.5;
    public Consumer<String> info = s -> {};
    public Consumer<Target> selListener = t -> {};

    double cRa = 41.0 * D2R, cDec = 41.0 * D2R; // démarrage vers M31/Persée
    double fov = 70;
    volatile double scale = 300;
    int W = 800, H = 600;
    float ps = 1;
    volatile Target sel;

    TextRenderer tr, trB;
    final List<Pick> picks = new ArrayList<>();
    volatile List<Pick> pickSnap = List.of();
    final List<Lab> labs = new ArrayList<>();

    static class Pick { float x, y; String name; double raDeg, decDeg; }
    static class Lab { float x, y; String s; float[] c; boolean big; }

    static GLCapabilities caps() {
        GLCapabilities c = new GLCapabilities(GLProfile.getMaxFixedFunc(true));
        c.setSampleBuffers(true); c.setNumSamples(4);
        return c;
    }

    public SkyPanel() {
        super(caps());
        addGLEventListener(this);
        MouseAdapter ma = new MouseAdapter() {
            Point last;
            public void mousePressed(MouseEvent e) { last = e.getPoint(); }
            public void mouseReleased(MouseEvent e) { last = null; }
            public void mouseDragged(MouseEvent e) {
                if (last == null) return;
                double dx = (e.getX() - last.x) * ps, dy = (e.getY() - last.y) * ps;
                last = e.getPoint();
                cRa = mod2pi(cRa + dx / (scale * Math.max(0.15, Math.cos(cDec))));
                cDec = Math.max(-89.7 * D2R, Math.min(89.7 * D2R, cDec + dy / scale));
                repaint();
            }
            public void mouseWheelMoved(MouseWheelEvent e) {
                fov *= Math.pow(1.18, e.getPreciseWheelRotation());
                fov = Math.max(0.05, Math.min(120, fov));
                repaint();
            }
            public void mouseMoved(MouseEvent e) {
                double[] c = unproject(e.getX() * ps, (getHeight() - e.getY()) * ps);
                info.accept("Curseur : " + raStr(c[0] * R2D) + "  " + decStr(c[1] * R2D)
                        + "   Champ : " + String.format(java.util.Locale.US, "%.2f°", fov)
                        + "   Mag ≤ " + magLim + (gaia.busy ? "   (Gaia…)" : ""));
            }
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() != MouseEvent.BUTTON1) return;
                float mx = (float) (e.getX() * ps), my = (float) ((getHeight() - e.getY()) * ps);
                Pick best = null; double bd = 20 * 20;
                for (Pick p : pickSnap) {
                    double d = (p.x - mx) * (p.x - mx) + (p.y - my) * (p.y - my);
                    if (d < bd) { bd = d; best = p; }
                }
                sel = best == null ? null : new Target(best.name, best.raDeg, best.decDeg);
                selListener.accept(sel);
                repaint();
            }
        };
        addMouseListener(ma); addMouseMotionListener(ma); addMouseWheelListener(ma);
        cat.loadAsync(s -> javax.swing.SwingUtilities.invokeLater(() -> info.accept(s)), this::repaint);
    }

    public Target find(String q) {
        Target t = cat.find(q);
        return t != null ? t : sol.find(q);
    }

    public void centerOn(Target t) {
        sel = t;
        cRa = mod2pi(t.raDeg * D2R); cDec = t.decDeg * D2R;
        if (fov > 25) fov = 25;
        selListener.accept(t);
        repaint();
    }

    public Target selection() { return sel; }

    // ---- projection stéréographique ----
    double sd0, cd0;

    float[] project(double ra, double dec) {
        double cd = Math.cos(dec), sd = Math.sin(dec), dra = ra - cRa;
        double cosc = sd0 * sd + cd0 * cd * Math.cos(dra);
        if (cosc < -0.3) return null;
        double k = 2 / (1 + cosc);
        double x = k * cd * Math.sin(dra), y = k * (cd0 * sd - sd0 * cd * Math.cos(dra));
        return new float[]{(float) (W / 2.0 - x * scale), (float) (H / 2.0 + y * scale)};
    }

    double[] unproject(double px, double py) {
        double x = (W / 2.0 - px) / scale, y = (py - H / 2.0) / scale;
        double rho = Math.hypot(x, y);
        if (rho < 1e-9) return new double[]{cRa, cDec};
        double c = 2 * Math.atan(rho / 2);
        double dec = Math.asin(Math.cos(c) * sd0 + y * Math.sin(c) * cd0 / rho);
        double ra = mod2pi(cRa + Math.atan2(x * Math.sin(c), rho * cd0 * Math.cos(c) - y * sd0 * Math.sin(c)));
        return new double[]{ra, dec};
    }

    boolean off(float[] p) { return p[0] < -30 || p[0] > W + 30 || p[1] < -30 || p[1] > H + 30; }

    void pick(float[] p, String name, double raDeg, double decDeg) {
        Pick k = new Pick(); k.x = p[0]; k.y = p[1]; k.name = name; k.raDeg = raDeg; k.decDeg = decDeg;
        picks.add(k);
    }

    void lab(float x, float y, String s, float[] c, boolean big) {
        Lab l = new Lab(); l.x = x; l.y = y; l.s = s; l.c = c; l.big = big;
        labs.add(l);
    }

    // ---- GLEventListener ----
    public void init(GLAutoDrawable d) {
        GL2 gl = d.getGL().getGL2();
        gl.glEnable(GL.GL_BLEND);
        gl.glBlendFunc(GL.GL_SRC_ALPHA, GL.GL_ONE_MINUS_SRC_ALPHA);
        gl.glEnable(GL2.GL_POINT_SMOOTH);
        gl.glEnable(GL.GL_LINE_SMOOTH);
        tr = new TextRenderer(new Font("SansSerif", Font.PLAIN, 11), true, false);
        trB = new TextRenderer(new Font("SansSerif", Font.BOLD, 13), true, false);
    }

    public void dispose(GLAutoDrawable d) {}

    public void reshape(GLAutoDrawable d, int x, int y, int w, int h) {}

    public void display(GLAutoDrawable d) {
        GL2 gl = d.getGL().getGL2();
        W = d.getSurfaceWidth(); H = d.getSurfaceHeight();
        ps = getWidth() > 0 ? (float) W / getWidth() : 1;
        gl.glViewport(0, 0, W, H);
        gl.glClearColor(0.015f, 0.025f, 0.06f, 1f);
        gl.glClear(GL.GL_COLOR_BUFFER_BIT);
        gl.glMatrixMode(GL2.GL_PROJECTION); gl.glLoadIdentity();
        gl.glOrtho(0, W, 0, H, -1, 1);
        gl.glMatrixMode(GL2.GL_MODELVIEW); gl.glLoadIdentity();

        scale = (H / 2.0) / (2 * Math.tan(fov * D2R / 4));
        sd0 = Math.sin(cDec); cd0 = Math.cos(cDec);
        picks.clear(); labs.clear();

        if (showGrid) drawGrid(gl);
        if (showConst) drawConst(gl);
        drawStars(gl);
        if (fov < 6 && magLim > 11.5) {
            gaia.ensure(cRa * R2D, cDec * R2D, Math.max(0.3, fov), magLim, this::repaint);
            drawGaia(gl);
        }
        if (showDso) drawDsos(gl);
        drawSolar(gl);
        drawTelescope(gl);
        drawSel(gl);

        pickSnap = List.copyOf(picks);
        tr.beginRendering(W, H);
        for (Lab l : labs) if (!l.big) { tr.setColor(l.c[0], l.c[1], l.c[2], .95f); tr.draw(l.s, (int) l.x, (int) l.y); }
        tr.endRendering();
        trB.beginRendering(W, H);
        for (Lab l : labs) if (l.big) { trB.setColor(l.c[0], l.c[1], l.c[2], 1f); trB.draw(l.s, (int) l.x, (int) l.y); }
        trB.endRendering();
    }

    // ---- éléments graphiques ----
    void poly(GL2 gl, List<double[]> pts) {
        boolean in = false; float lx = 0, ly = 0;
        for (double[] q : pts) {
            float[] p = project(q[0], q[1]);
            if (p == null) { if (in) { gl.glEnd(); in = false; } continue; }
            if (in && (Math.abs(p[0] - lx) > W || Math.abs(p[1] - ly) > H)) { gl.glEnd(); in = false; }
            if (!in) { gl.glBegin(GL.GL_LINE_STRIP); in = true; }
            gl.glVertex2f(p[0], p[1]); lx = p[0]; ly = p[1];
        }
        if (in) gl.glEnd();
    }

    void drawGrid(GL2 gl) {
        gl.glLineWidth(1);
        gl.glColor4f(.3f, .42f, .62f, .35f);
        double sr = fov > 60 ? 30 : fov > 25 ? 15 : fov > 8 ? 5 : fov > 2 ? 1 : 0.25;
        double sd = fov > 60 ? 15 : fov > 25 ? 10 : fov > 8 ? 5 : fov > 2 ? 1 : 0.25;
        double ra0 = cRa * R2D, de0 = cDec * R2D, f = Math.max(fov, 1);
        double rspan = Math.min(181, 2.5 * f / Math.max(0.2, cd0)), dspan = Math.min(91, 2 * f);
        double step = Math.max(0.5, sd / 4);
        for (double r = Math.floor((ra0 - rspan) / sr) * sr; r <= ra0 + rspan; r += sr) {
            List<double[]> p = new ArrayList<>();
            for (double dd = Math.max(-88, de0 - dspan); dd <= Math.min(88, de0 + dspan); dd += step)
                p.add(new double[]{r * D2R, dd * D2R});
            poly(gl, p);
        }
        for (double dd = -80; dd <= 80; dd += sd) {
            if (Math.abs(dd - de0) > dspan) continue;
            List<double[]> p = new ArrayList<>();
            for (double r = ra0 - rspan; r <= ra0 + rspan; r += step)
                p.add(new double[]{r * D2R, dd * D2R});
            poly(gl, p);
        }
    }

    void drawConst(GL2 gl) {
        gl.glLineWidth(1.2f);
        gl.glColor4f(.25f, .55f, .85f, .55f);
        synchronized (cat.constLines) {
            for (double[][] line : cat.constLines) {
                List<double[]> p = new ArrayList<>(line.length);
                for (double[] q : line) p.add(q);
                poly(gl, p);
            }
        }
    }

    void drawStars(GL2 gl) {
        int n = cat.nStars;
        if (n == 0) return;
        float[] ra = cat.starRa, de = cat.starDec, mg = cat.starMag;
        double lim = magLim;
        for (int s = 8; s >= 1; s--) {
            gl.glPointSize(s);
            gl.glBegin(GL.GL_POINTS);
            for (int i = 0; i < n; i++) {
                float m = mg[i];
                if (m > lim) continue;
                int sz = (int) Math.max(1, Math.min(8, (lim - m) * 0.8 + 1));
                if (sz != s) continue;
                float[] p = project(ra[i], de[i]);
                if (p == null || off(p)) continue;
                float a = (float) Math.max(.35, Math.min(1, (lim - m) * .22 + .4));
                gl.glColor4f(.93f, .95f, 1f, a);
                gl.glVertex2f(p[0], p[1]);
            }
            gl.glEnd();
        }
        // étoiles brillantes nommées
        for (int i = 0; i < Catalogs.NAMED_N.length; i++) {
            float[] p = project(Catalogs.NAMED_RA[i] * D2R, Catalogs.NAMED_DE[i] * D2R);
            if (p == null || off(p)) continue;
            pick(p, Catalogs.NAMED_N[i], Catalogs.NAMED_RA[i], Catalogs.NAMED_DE[i]);
            if (showLabels && fov < 110)
                lab(p[0] + 6, p[1] + 4, Catalogs.NAMED_N[i], new float[]{.8f, .85f, 1f}, false);
        }
    }

    void drawGaia(GL2 gl) {
        for (float[] arr : gaia.view()) {
            gl.glPointSize(1.6f);
            gl.glBegin(GL.GL_POINTS);
            for (int i = 0; i + 2 < arr.length; i += 3) {
                if (arr[i + 2] > magLim) continue;
                float[] p = project(arr[i], arr[i + 1]);
                if (p == null || off(p)) continue;
                float a = (float) Math.max(.25, Math.min(.9, (magLim - arr[i + 2]) * .2 + .3));
                gl.glColor4f(.85f, .88f, 1f, a);
                gl.glVertex2f(p[0], p[1]);
            }
            gl.glEnd();
        }
    }

    static final float[][] DSO_COL = {
        {1f, .5f, .4f},     // galaxie
        {1f, .9f, .45f},    // amas globulaire
        {.95f, .85f, .35f}, // amas ouvert
        {.45f, 1f, .55f},   // nébuleuse
        {.45f, .9f, 1f},    // néb. planétaire
        {.65f, .65f, .65f}};// autre

    void drawDsos(GL2 gl) {
        double dsoLim = magLim + 2;
        boolean wide = fov > 40;
        double pxPerDeg = scale * D2R;
        gl.glLineWidth(1.3f);
        synchronized (cat.dsos) {
            for (Catalogs.DSO o : cat.dsos) {
                if (wide && o.messier == null && o.mag > 8) continue;
                if (o.messier == null && o.mag > dsoLim) continue;
                float[] p = project(o.ra, o.dec);
                if (p == null || off(p)) continue;
                float r = (float) Math.max(4, Math.min(120, o.majAx / 60.0 * pxPerDeg / 2));
                float[] c = DSO_COL[o.type];
                gl.glColor4f(c[0], c[1], c[2], .9f);
                switch (o.type) {
                    case 0 -> ellipse(gl, p[0], p[1], r);
                    case 1 -> { circle(gl, p[0], p[1], r, false); cross(gl, p[0], p[1], r); }
                    case 3 -> square(gl, p[0], p[1], r);
                    case 4 -> { circle(gl, p[0], p[1], Math.max(3, r * .6f), false); cross(gl, p[0], p[1], r + 3); }
                    default -> circle(gl, p[0], p[1], r, false);
                }
                String nm = o.messier != null ? o.messier : o.name;
                pick(p, o.messier != null ? o.messier + " · " + o.name : o.name, o.ra * R2D, o.dec * R2D);
                if (showLabels && (o.messier != null && fov < 80 || fov < 12))
                    lab(p[0] + r + 3, p[1] + 3, nm, c, o.messier != null);
            }
        }
    }

    void drawSolar(GL2 gl) {
        for (SolarSystem.Body b : sol.bodies()) {
            boolean smallBody = b.type.equals("asteroid") || b.type.equals("comet");
            if (smallBody && b.mag > magLim + 3) continue;
            float[] p = project(b.raDeg * D2R, b.decDeg * D2R);
            if (p == null || off(p)) continue;
            gl.glColor4f(b.rgb[0], b.rgb[1], b.rgb[2], 1f);
            float r;
            switch (b.type) {
                case "sun", "moon" -> { r = 10; circle(gl, p[0], p[1], r, true); }
                case "planet" -> { r = 5; circle(gl, p[0], p[1], r, true); }
                case "comet" -> {
                    r = 3; circle(gl, p[0], p[1], r, true);
                    gl.glBegin(GL.GL_LINES);
                    gl.glVertex2f(p[0] + 2, p[1] + 2); gl.glVertex2f(p[0] + 12, p[1] + 12);
                    gl.glVertex2f(p[0] + 4, p[1]); gl.glVertex2f(p[0] + 13, p[1] + 8);
                    gl.glEnd();
                }
                default -> { r = 3; cross(gl, p[0], p[1], 5); circle(gl, p[0], p[1], 2, true); }
            }
            pick(p, b.name, b.raDeg, b.decDeg);
            if (showLabels) lab(p[0] + r + 4, p[1] + 3, b.name, b.rgb, !smallBody);
        }
    }

    void drawTelescope(GL2 gl) {
        if (tel == null || tel.pos == null) return;
        float[] p = project(tel.pos[0] * D2R, tel.pos[1] * D2R);
        if (p == null) return;
        gl.glColor4f(1f, .25f, .25f, .95f);
        gl.glLineWidth(1.6f);
        circle(gl, p[0], p[1], 14, false);
        gl.glBegin(GL.GL_LINES);
        gl.glVertex2f(p[0] - 22, p[1]); gl.glVertex2f(p[0] - 8, p[1]);
        gl.glVertex2f(p[0] + 8, p[1]); gl.glVertex2f(p[0] + 22, p[1]);
        gl.glVertex2f(p[0], p[1] - 22); gl.glVertex2f(p[0], p[1] - 8);
        gl.glVertex2f(p[0], p[1] + 8); gl.glVertex2f(p[0], p[1] + 22);
        gl.glEnd();
        lab(p[0] + 18, p[1] + 14, "Télescope", new float[]{1f, .4f, .4f}, true);
    }

    void drawSel(GL2 gl) {
        if (sel == null) return;
        float[] p = project(sel.raDeg * D2R, sel.decDeg * D2R);
        if (p == null) return;
        gl.glColor4f(.8f, .45f, 1f, .95f);
        gl.glLineWidth(1.8f);
        circle(gl, p[0], p[1], 16, false);
        lab(p[0] + 14, p[1] - 22, sel.name, new float[]{.85f, .6f, 1f}, true);
    }

    void circle(GL2 gl, float x, float y, float r, boolean fill) {
        gl.glBegin(fill ? GL2.GL_TRIANGLE_FAN : GL.GL_LINE_LOOP);
        for (int i = 0; i < 28; i++) {
            double a = i * Math.PI / 14;
            gl.glVertex2f(x + (float) (r * Math.cos(a)), y + (float) (r * Math.sin(a)));
        }
        gl.glEnd();
    }

    void ellipse(GL2 gl, float x, float y, float r) {
        gl.glBegin(GL.GL_LINE_LOOP);
        for (int i = 0; i < 28; i++) {
            double a = i * Math.PI / 14;
            gl.glVertex2f(x + (float) (r * Math.cos(a)), y + (float) (r * 0.5 * Math.sin(a)));
        }
        gl.glEnd();
    }

    void square(GL2 gl, float x, float y, float r) {
        gl.glBegin(GL.GL_LINE_LOOP);
        gl.glVertex2f(x - r, y - r); gl.glVertex2f(x + r, y - r);
        gl.glVertex2f(x + r, y + r); gl.glVertex2f(x - r, y + r);
        gl.glEnd();
    }

    void cross(GL2 gl, float x, float y, float r) {
        gl.glBegin(GL.GL_LINES);
        gl.glVertex2f(x - r, y); gl.glVertex2f(x + r, y);
        gl.glVertex2f(x, y - r); gl.glVertex2f(x, y + r);
        gl.glEnd();
    }
}
