using System;
using System.Globalization;

namespace StarSelector.Astro
{
    /// <summary>Portage de sky.astro.Astro (Java) — calculs astronomiques de base.</summary>
    public static class AstroMath
    {
        public const double D2R = Math.PI / 180.0;
        public const double R2D = 180.0 / Math.PI;

        /// <summary>Jour julien à partir de l'heure UTC courante.</summary>
        public static double JdNow()
            => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() / 86400000.0 + 2440587.5;

        public static double Mod2Pi(double a)
        {
            a %= 2 * Math.PI;
            return a < 0 ? a + 2 * Math.PI : a;
        }

        /// <summary>Équation de Kepler (e &lt; 1).</summary>
        public static double Kepler(double m, double e)
        {
            double E = e < 0.8 ? m : Math.PI;
            for (int i = 0; i < 40; i++)
            {
                double d = (E - e * Math.Sin(E) - m) / (1 - e * Math.Cos(E));
                E -= d;
                if (Math.Abs(d) < 1e-10) break;
            }
            return E;
        }

        /// <summary>xyz écliptique J2000 -> {ra, dec, dist} équatorial (rad).</summary>
        public static double[] EqFromEcl(double x, double y, double z)
        {
            double e = 23.4392911 * D2R, ce = Math.Cos(e), se = Math.Sin(e);
            double y2 = y * ce - z * se, z2 = y * se + z * ce;
            double ra = Mod2Pi(Math.Atan2(y2, x));
            double dec = Math.Atan2(z2, Math.Sqrt(x * x + y2 * y2));
            return new[] { ra, dec, Math.Sqrt(x * x + y * y + z * z) };
        }

        /// <summary>Position héliocentrique écliptique depuis éléments képlériens (rad, UA).</summary>
        public static double[] HelioKepler(double a, double e, double i, double om, double w, double m)
        {
            double E = Kepler(Mod2Pi(m), e);
            double xv = a * (Math.Cos(E) - e), yv = a * Math.Sqrt(1 - e * e) * Math.Sin(E);
            double cw = Math.Cos(w), sw = Math.Sin(w), co = Math.Cos(om), so = Math.Sin(om),
                   ci = Math.Cos(i), si = Math.Sin(i);
            return new[]
            {
                (cw * co - sw * so * ci) * xv + (-sw * co - cw * so * ci) * yv,
                (cw * so + sw * co * ci) * xv + (-sw * so + cw * co * ci) * yv,
                (sw * si) * xv + (cw * si) * yv
            };
        }

        public static string RaStr(double raDeg)
        {
            double h = Mod2Pi(raDeg * D2R) * R2D / 15;
            int H = (int)h, M = (int)((h - H) * 60);
            double S = ((h - H) * 60 - M) * 60;
            return string.Format(CultureInfo.InvariantCulture, "{0:00}h{1:00}m{2:00.0}s", H, M, S);
        }

        public static string DecStr(double d)
        {
            string s = d < 0 ? "-" : "+";
            d = Math.Abs(d);
            int D = (int)d, M = (int)((d - D) * 60);
            double S = ((d - D) * 60 - M) * 60;
            return string.Format(CultureInfo.InvariantCulture, "{0}{1:00}\u00b0{2:00}'{3:00.0}\"", s, D, M, S);
        }

        /// <summary>
        /// Convertit (RA, Dec) en degrés vers un vecteur unitaire 3D sur la sphère céleste.
        /// Repère main gauche Unity : X droite, Y haut, Z avant. RA croît vers la gauche (comme la voûte vue de l'intérieur).
        /// </summary>
        public static UnityEngine.Vector3 ToCelestial(double raDeg, double decDeg, float radius)
        {
            double ra = raDeg * D2R, dec = decDeg * D2R;
            float x = (float)(Math.Cos(dec) * Math.Sin(ra));
            float y = (float)(Math.Sin(dec));
            float z = (float)(Math.Cos(dec) * Math.Cos(ra));
            return new UnityEngine.Vector3(-x, y, z) * radius;   // -x : RA vers la gauche vu de l'intérieur
        }
    }
}
