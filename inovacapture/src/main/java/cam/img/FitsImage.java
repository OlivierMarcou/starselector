package cam.img;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Lecture FITS minimale (8/16 bits, 2D) + preview avec dématriçage superpixel et étirement auto. */
public class FitsImage {
    public int width, height, bitpix;
    public String bayer;            // RGGB/BGGR/GRBG/GBRG ou null
    public double exptime;
    public short[] px;              // valeurs non signées dans des short

    public static FitsImage parse(byte[] fits) {
        var f = new FitsImage();
        long bzero = 0;
        int pos = 0;
        boolean end = false;
        while (!end) {
            for (int i = 0; i < 36; i++, pos += 80) {
                String card = new String(fits, pos, 80, StandardCharsets.US_ASCII);
                String key = card.substring(0, Math.min(8, card.length())).trim();
                String val = card.length() > 10 ? card.substring(10).split("/")[0].trim() : "";
                switch (key) {
                    case "BITPIX" -> f.bitpix = Integer.parseInt(val);
                    case "NAXIS1" -> f.width = Integer.parseInt(val);
                    case "NAXIS2" -> f.height = Integer.parseInt(val);
                    case "BZERO" -> bzero = (long) Double.parseDouble(val);
                    case "EXPTIME" -> f.exptime = Double.parseDouble(val);
                    case "BAYERPAT" -> f.bayer = val.replace("'", "").trim();
                    case "END" -> end = true;
                }
            }
        }
        int n = f.width * f.height;
        f.px = new short[n];
        if (f.bitpix == 16) {
            for (int i = 0; i < n; i++) {
                int v = (short) ((fits[pos + 2 * i] & 0xFF) << 8 | (fits[pos + 2 * i + 1] & 0xFF));
                f.px[i] = (short) Math.clamp(v + bzero, 0, 65535);
            }
        } else if (f.bitpix == 8) {
            for (int i = 0; i < n; i++) f.px[i] = (short) ((fits[pos + i] & 0xFF) << 8);
        } else throw new RuntimeException("BITPIX " + f.bitpix + " non géré");
        return f;
    }

    /** Preview demi-résolution si Bayer (superpixel), pleine si mono, étirement percentiles + gamma 0.5. */
    public BufferedImage preview() {
        if (bayer == null) {
            float[] g = new float[px.length];
            for (int i = 0; i < px.length; i++) g[i] = px[i] & 0xFFFF;
            return stretch(g, g, g, width, height);
        }
        int pw = width / 2, ph = height / 2, n = pw * ph;
        float[] r = new float[n], g = new float[n], b = new float[n];
        int pat = switch (bayer) { case "RGGB" -> 0; case "BGGR" -> 1; case "GRBG" -> 2; default -> 3; };
        for (int y = 0; y < ph; y++)
            for (int x = 0; x < pw; x++) {
                int o = 2 * y * width + 2 * x, i = y * pw + x;
                int p00 = px[o] & 0xFFFF, p01 = px[o + 1] & 0xFFFF;
                int p10 = px[o + width] & 0xFFFF, p11 = px[o + width + 1] & 0xFFFF;
                switch (pat) {
                    case 0 -> { r[i] = p00; g[i] = (p01 + p10) / 2f; b[i] = p11; }
                    case 1 -> { b[i] = p00; g[i] = (p01 + p10) / 2f; r[i] = p11; }
                    case 2 -> { g[i] = (p00 + p11) / 2f; r[i] = p01; b[i] = p10; }
                    default -> { g[i] = (p00 + p11) / 2f; b[i] = p01; r[i] = p10; }
                }
            }
        return stretch(r, g, b, pw, ph);
    }

    static BufferedImage stretch(float[] r, float[] g, float[] b, int w, int h) {
        int n = r.length;
        float[] s = new float[Math.min(n, 200_000)];
        double step = (double) n / s.length;
        for (int i = 0; i < s.length; i++) {
            int j = (int) (i * step);
            s[i] = (r[j] + g[j] + b[j]) / 3f;
        }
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

    static int c(float v, float lo, float k) {
        return (int) (Math.sqrt(Math.clamp((v - lo) * k, 0f, 1f)) * 255);
    }
}
