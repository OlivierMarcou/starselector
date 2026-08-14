package cam.img;

import java.awt.image.BufferedImage;
import java.util.Arrays;

public class Debayer {

    /**
     * Preview couleur demi-résolution : chaque cellule Bayer 2x2 donne un pixel RGB
     * (superpixel, rapide et sans artefact). Mono : moyenne 2x2. Étirement auto.
     */
    public static BufferedImage preview(short[] px, int w, int h, String bayer) {
        int pw = w / 2, ph = h / 2, n = pw * ph;
        float[] r = new float[n], g = new float[n], b = new float[n];
        int pat = bayer == null ? -1 : switch (bayer) {
            case "RGGB" -> 0; case "BGGR" -> 1; case "GRBG" -> 2; default -> 3;
        };
        for (int y = 0; y < ph; y++)
            for (int x = 0; x < pw; x++) {
                int o = 2 * y * w + 2 * x, i = y * pw + x;
                int p00 = px[o] & 0xFFFF, p01 = px[o + 1] & 0xFFFF;
                int p10 = px[o + w] & 0xFFFF, p11 = px[o + w + 1] & 0xFFFF;
                switch (pat) {
                    case 0 -> { r[i] = p00; g[i] = (p01 + p10) / 2f; b[i] = p11; }
                    case 1 -> { b[i] = p00; g[i] = (p01 + p10) / 2f; r[i] = p11; }
                    case 2 -> { g[i] = (p00 + p11) / 2f; r[i] = p01; b[i] = p10; }
                    case 3 -> { g[i] = (p00 + p11) / 2f; b[i] = p01; r[i] = p10; }
                    default -> r[i] = g[i] = b[i] = (p00 + p01 + p10 + p11) / 4f;
                }
            }
        return stretch(r, g, b, pw, ph);
    }

    /** Étirement linéaire entre percentiles 0.1 et 99.9 + gamma 0.5 (adapté astro). */
    static BufferedImage stretch(float[] r, float[] g, float[] b, int w, int h) {
        int n = r.length;
        float[] s = new float[n];
        for (int i = 0; i < n; i++) s[i] = (r[i] + g[i] + b[i]) / 3f;
        s = sample(s, 200_000);
        Arrays.sort(s);
        float lo = s[(int) (s.length * 0.001)], hi = s[Math.min(s.length - 1, (int) (s.length * 0.999))];
        if (hi <= lo) hi = lo + 1;
        float k = 1f / (hi - lo);
        int[] rgb = new int[n];
        for (int i = 0; i < n; i++)
            rgb[i] = (c(r[i], lo, k) << 16) | (c(g[i], lo, k) << 8) | c(b[i], lo, k);
        var img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, w, h, rgb, 0, w);
        return img;
    }

    static float[] sample(float[] v, int max) {
        if (v.length <= max) return v;
        float[] out = new float[max];
        double step = (double) v.length / max;
        for (int i = 0; i < max; i++) out[i] = v[(int) (i * step)];
        return out;
    }

    static int c(float v, float lo, float k) {
        return (int) (Math.sqrt(Math.clamp((v - lo) * k, 0f, 1f)) * 255);
    }
}
