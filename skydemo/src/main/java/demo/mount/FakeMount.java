package demo.mount;

/**
 * Monture simulée. Position en degrés (RA/Dec). Le suivi sidéral fige la cible apparente
 * (la monture compense la rotation terrestre), donc au repos RA/Dec restent constants.
 * Un GOTO fait glisser la position vers la cible à vitesse finie ; le SYNC recale d'un coup.
 */
public class FakeMount {
    public volatile double ra = 101.287, dec = -16.716;     // Sirius par défaut
    volatile double targetRa = ra, targetDec = dec;
    public volatile boolean tracking = true, aligned = true, slewing = false;
    public volatile String name = "Monture démo";

    static final double SLEW_DPS = 6.0;                      // vitesse de pointage °/s
    long last = System.nanoTime();

    public synchronized void goTo(double r, double d) {
        targetRa = norm(r); targetDec = clamp(d);
        slewing = true;
    }

    public synchronized void sync(double r, double d) {
        ra = targetRa = norm(r); dec = targetDec = clamp(d);
        slewing = false;
    }

    public synchronized void setTracking(boolean t) { tracking = t; }

    /** Avance la simulation. À appeler périodiquement (ex. 20 Hz). */
    public synchronized void step() {
        long now = System.nanoTime();
        double dt = (now - last) / 1e9;
        last = now;
        if (dt <= 0 || dt > 1) { return; }

        if (slewing) {
            double dRa = shortest(targetRa - ra), dDec = targetDec - dec;
            double dist = Math.hypot(dRa, dDec), maxStep = SLEW_DPS * dt;
            if (dist <= maxStep) { ra = targetRa; dec = targetDec; slewing = false; }
            else { ra = norm(ra + dRa / dist * maxStep); dec += dDec / dist * maxStep; }
        } else if (!tracking) {
            // suivi coupé : la cible « défile » (la Terre tourne, la monture ne compense plus)
            ra = norm(ra + 360.0 / 86164.0 * dt);            // ~15"/s sidéral
            targetRa = ra;
        }
        // suivi actif et pas de slew : position stable (cas nominal)
    }

    static double norm(double d) { return ((d % 360) + 360) % 360; }
    static double clamp(double d) { return Math.max(-90, Math.min(90, d)); }
    static double shortest(double d) { d = ((d % 360) + 360) % 360; return d > 180 ? d - 360 : d; }
}
