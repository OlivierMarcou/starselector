package sky.astro;

public final class Astro {
    public static final double D2R = Math.PI / 180.0, R2D = 180.0 / Math.PI;

    public static double jdNow() { return System.currentTimeMillis() / 86400000.0 + 2440587.5; }

    public static double mod2pi(double a) { a %= 2 * Math.PI; return a < 0 ? a + 2 * Math.PI : a; }

    /** Equation de Kepler (e < 1). */
    public static double kepler(double M, double e) {
        double E = e < 0.8 ? M : Math.PI;
        for (int i = 0; i < 40; i++) {
            double d = (E - e * Math.sin(E) - M) / (1 - e * Math.cos(E));
            E -= d;
            if (Math.abs(d) < 1e-10) break;
        }
        return E;
    }

    /** xyz écliptique J2000 -> {ra, dec, dist} équatorial (rad). */
    public static double[] eqFromEcl(double x, double y, double z) {
        double e = 23.4392911 * D2R, ce = Math.cos(e), se = Math.sin(e);
        double y2 = y * ce - z * se, z2 = y * se + z * ce;
        double ra = mod2pi(Math.atan2(y2, x));
        double dec = Math.atan2(z2, Math.hypot(x, y2));
        return new double[]{ra, dec, Math.sqrt(x * x + y * y + z * z)};
    }

    /** Position héliocentrique écliptique depuis éléments képlériens (rad, UA). */
    public static double[] helioKepler(double a, double e, double i, double om, double w, double M) {
        double E = kepler(mod2pi(M), e);
        double xv = a * (Math.cos(E) - e), yv = a * Math.sqrt(1 - e * e) * Math.sin(E);
        double cw = Math.cos(w), sw = Math.sin(w), co = Math.cos(om), so = Math.sin(om), ci = Math.cos(i), si = Math.sin(i);
        return new double[]{
            (cw * co - sw * so * ci) * xv + (-sw * co - cw * so * ci) * yv,
            (cw * so + sw * co * ci) * xv + (-sw * so + cw * co * ci) * yv,
            (sw * si) * xv + (cw * si) * yv};
    }

    public static String raStr(double raDeg) {
        double h = mod2pi(raDeg * D2R) * R2D / 15;
        int H = (int) h; int M = (int) ((h - H) * 60); double S = ((h - H) * 60 - M) * 60;
        return String.format(java.util.Locale.US, "%02dh%02dm%04.1fs", H, M, S);
    }

    public static String decStr(double d) {
        String s = d < 0 ? "-" : "+"; d = Math.abs(d);
        int D = (int) d; int M = (int) ((d - D) * 60); double S = ((d - D) * 60 - M) * 60;
        return String.format(java.util.Locale.US, "%s%02d°%02d'%04.1f\"", s, D, M, S);
    }
}
