package cam.img;

import java.awt.image.BufferedImage;
import java.util.Arrays;

/** Preview mono pleine résolution : étirement percentiles 0.1/99.9 + gamma 0.5 (l'Audine est monochrome). */
public class Preview {

    public static BufferedImage mono(short[] px, int w, int h) {
        int n = px.length;
        float[] s = new float[Math.min(n, 200_000)];
        double step = (double) n / s.length;
        for (int i = 0; i < s.length; i++) s[i] = px[(int) (i * step)] & 0xFFFF;
        Arrays.sort(s);
        float lo = s[(int) (s.length * 0.001)], hi = s[Math.min(s.length - 1, (int) (s.length * 0.999))];
        if (hi <= lo) hi = lo + 1;
        float k = 1f / (hi - lo);
        int[] rgb = new int[n];
        for (int i = 0; i < n; i++) {
            int v = (int) (Math.sqrt(Math.clamp(((px[i] & 0xFFFF) - lo) * k, 0f, 1f)) * 255);
            rgb[i] = (v << 16) | (v << 8) | v;
        }
        var img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, w, h, rgb, 0, w);
        return img;
    }
}
