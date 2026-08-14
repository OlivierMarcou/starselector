package demo.cam;

import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * Génère une fausse image de ciel : champ d'étoiles déterministe (fonction de la position pointée),
 * bruit de fond, étoiles avec PSF gaussienne, légère défocalisation optionnelle.
 * L'image dépend de RA/Dec : en déplaçant la monture depuis la carte, le champ change.
 */
public class StarField {

    public static BufferedImage render(double raDeg, double decDeg, int w, int h, double expSec, long seed) {
        float[] buf = new float[w * h];

        // --- fond de ciel + gradient léger ---
        float sky = (float) (300 + expSec * 8);
        for (int i = 0; i < buf.length; i++) buf[i] = sky;

        // --- étoiles : grille de "cellules célestes" autour du centre, stables dans le temps ---
        double fovDeg = 1.5;                                  // champ simulé
        double scale = w / fovDeg;                            // px par degré
        double cosD = Math.cos(Math.toRadians(decDeg));
        Random cell = new Random();
        int span = 2;
        int cRa = (int) Math.floor(raDeg / fovDeg), cDe = (int) Math.floor(decDeg / fovDeg);
        for (int gx = cRa - span; gx <= cRa + span; gx++)
            for (int gy = cDe - span; gy <= cDe + span; gy++) {
                cell.setSeed(((long) gx * 73856093L) ^ ((long) gy * 19349663L) ^ seed);
                int nStars = 12 + cell.nextInt(28);
                for (int s = 0; s < nStars; s++) {
                    double sraCell = (gx + cell.nextDouble()) * fovDeg;
                    double sdeCell = (gy + cell.nextDouble()) * fovDeg;
                    double dx = shortest(sraCell - raDeg) * cosD * scale + w / 2.0;
                    double dy = (decDeg - sdeCell) * scale + h / 2.0;
                    if (dx < -5 || dx >= w + 5 || dy < -5 || dy >= h + 5) continue;
                    double mag = 2 + cell.nextDouble() * 9;
                    float peak = (float) (60000 * Math.pow(10, -0.4 * (mag - 2)) * Math.min(1, expSec / 5.0)) + 400;
                    double sigma = 1.1 + cell.nextDouble() * 0.5;
                    splat(buf, w, h, dx, dy, peak, sigma);
                }
            }

        // --- bruit (photonique + lecture) ---
        var rnd = new Random(seed * 6364136223846793005L + (long) (raDeg * 1000));
        for (int i = 0; i < buf.length; i++) {
            double shot = Math.sqrt(Math.max(buf[i], 1)) * rnd.nextGaussian();
            double read = 12 * rnd.nextGaussian();
            buf[i] = (float) Math.max(0, Math.min(65535, buf[i] + shot + read));
        }

        // --- conversion 16 bits gris ---
        var img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        // étirement simple pour le rendu JPEG
        float lo = sky * 0.8f, hi = 8000;
        int[] rgb = new int[w * h];
        for (int i = 0; i < buf.length; i++) {
            int v = (int) (Math.sqrt(Math.max(0, Math.min(1, (buf[i] - lo) / (hi - lo)))) * 255);
            rgb[i] = (v << 16) | (v << 8) | v;
        }
        img.setRGB(0, 0, w, h, rgb, 0, w);
        return img;
    }

    static void splat(float[] buf, int w, int h, double cx, double cy, float peak, double sigma) {
        int r = (int) Math.ceil(sigma * 3);
        double s2 = 2 * sigma * sigma;
        for (int y = (int) cy - r; y <= cy + r; y++) {
            if (y < 0 || y >= h) continue;
            for (int x = (int) cx - r; x <= cx + r; x++) {
                if (x < 0 || x >= w) continue;
                double d2 = (x - cx) * (x - cx) + (y - cy) * (y - cy);
                buf[y * w + x] += (float) (peak * Math.exp(-d2 / s2));
            }
        }
    }

    static double shortest(double d) { d = ((d % 360) + 360) % 360; return d > 180 ? d - 360 : d; }
}
