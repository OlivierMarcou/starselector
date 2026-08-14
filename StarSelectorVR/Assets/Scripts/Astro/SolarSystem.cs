using System;
using System.Collections.Generic;
using UnityEngine;
using static StarSelector.Astro.AstroMath;

namespace StarSelector.Astro
{
    /// <summary>Portage de sky.astro.SolarSystem — positions du Soleil, de la Lune et des planètes.</summary>
    public class SolarSystem
    {
        public class Body
        {
            public string Name;
            public string Type;     // sun moon planet asteroid comet
            public double RaDeg, DecDeg, Mag;
            public Color Rgb;
            public Body(string n, string t, double[] eq, double mag, Color c)
            { Name = n; Type = t; RaDeg = eq[0] * R2D; DecDeg = eq[1] * R2D; Mag = mag; Rgb = c; }
        }

        static readonly string[] PN = { "Mercure", "Vénus", "Terre", "Mars", "Jupiter", "Saturne", "Uranus", "Neptune" };

        // a, e, I, L, varpi, Omega (UA, deg) + dérives /siècle (Standish 1800-2050)
        static readonly double[][] EL = {
            new[]{0.38709927, 0.20563593, 7.00497902, 252.25032350, 77.45779628, 48.33076593},
            new[]{0.72333566, 0.00677672, 3.39467605, 181.97909950, 131.60246718, 76.67984255},
            new[]{1.00000261, 0.01671123, -0.00001531, 100.46457166, 102.93768193, 0.0},
            new[]{1.52371034, 0.09339410, 1.84969142, -4.55343205, -23.94362959, 49.55953891},
            new[]{5.20288700, 0.04838624, 1.30439695, 34.39644051, 14.72847983, 100.47390909},
            new[]{9.53667594, 0.05386179, 2.48599187, 49.95424423, 92.59887831, 113.66242448},
            new[]{19.18916464, 0.04725744, 0.77263783, 313.23810451, 170.95427630, 74.01692503},
            new[]{30.06992276, 0.00859048, 1.77004347, -55.12002969, 44.96476227, 131.78422574}};
        static readonly double[][] RT = {
            new[]{0.00000037, 0.00001906, -0.00594749, 149472.67411175, 0.16047689, -0.12534081},
            new[]{0.00000390, -0.00004107, -0.00078890, 58517.81538729, 0.00268329, -0.27769418},
            new[]{0.00000562, -0.00004392, -0.01294668, 35999.37244981, 0.32327364, 0.0},
            new[]{0.00001847, 0.00007882, -0.00813131, 19140.30268499, 0.44441088, -0.29257343},
            new[]{-0.00011607, -0.00013253, -0.00183714, 3034.74612775, 0.21252668, 0.20469106},
            new[]{-0.00125060, -0.00050991, 0.00193609, 1222.49362201, -0.41897216, -0.28867794},
            new[]{-0.00196176, -0.00004397, -0.00242939, 428.48202785, 0.40805281, 0.04240589},
            new[]{0.00026291, 0.00005105, 0.00035372, 218.45945325, -0.32241464, -0.00508664}};
        static readonly double[] PM = { -0.36, -4.34, 0, -1.51, -9.25, -8.88, -7.19, -6.87 };
        static readonly Color[] PC = {
            new(.8f,.8f,.8f), new(1f,.95f,.8f), new(0,0,0), new(1f,.45f,.3f),
            new(1f,.85f,.6f), new(1f,.92f,.65f), new(.6f,.95f,1f), new(.4f,.6f,1f)};

        List<Body> _cache;
        double _cacheJd;

        static double[] Sub(double[] a, double[] b) => new[] { a[0] - b[0], a[1] - b[1], a[2] - b[2] };
        static double Len(double[] v) => Math.Sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);

        static double[] HelioPlanet(int i, double T)
        {
            double a = EL[i][0] + RT[i][0] * T, e = EL[i][1] + RT[i][1] * T;
            double I = (EL[i][2] + RT[i][2] * T) * D2R, L = (EL[i][3] + RT[i][3] * T) * D2R;
            double vp = (EL[i][4] + RT[i][4] * T) * D2R, Om = (EL[i][5] + RT[i][5] * T) * D2R;
            return HelioKepler(a, e, I, Om, vp - Om, L - vp);
        }

        public List<Body> Bodies()
        {
            double jd = JdNow();
            if (_cache != null && Math.Abs(jd - _cacheJd) < 2e-4) return _cache;
            double T = (jd - 2451545.0) / 36525.0;
            double[] earth = HelioPlanet(2, T);
            var outList = new List<Body>
            {
                new("Soleil", "sun", EqFromEcl(-earth[0], -earth[1], -earth[2]), -26.7, new Color(1f, .95f, .35f))
            };
            // Lune (basse précision, suffisant pour une carte)
            double d = jd - 2451545.0;
            double Lm = (218.316 + 13.176396 * d) * D2R, Mm = (134.963 + 13.064993 * d) * D2R, F = (93.272 + 13.229350 * d) * D2R;
            double lon = Lm + 6.289 * D2R * Math.Sin(Mm), lat = 5.128 * D2R * Math.Sin(F);
            outList.Add(new Body("Lune", "moon",
                EqFromEcl(Math.Cos(lat) * Math.Cos(lon), Math.Cos(lat) * Math.Sin(lon), Math.Sin(lat)),
                -12.5, new Color(.85f, .85f, .82f)));
            for (int i = 0; i < 8; i++)
            {
                if (i == 2) continue;
                double[] p = HelioPlanet(i, T), g = Sub(p, earth);
                outList.Add(new Body(PN[i], "planet", EqFromEcl(g[0], g[1], g[2]),
                    PM[i] + 5 * Math.Log10(Math.Max(1e-6, Len(p) * Len(g))), PC[i]));
            }
            _cache = outList; _cacheJd = jd;
            return outList;
        }

        public CelestialTarget Find(string q)
        {
            string n = Norm(q);
            foreach (var b in Bodies())
                if (Norm(b.Name).Contains(n))
                    return new CelestialTarget(b.Name, b.RaDeg, b.DecDeg);
            return null;
        }

        static string Norm(string s)
        {
            var d = s.Normalize(System.Text.NormalizationForm.FormD);
            var sb = new System.Text.StringBuilder();
            foreach (var c in d)
                if (System.Globalization.CharUnicodeInfo.GetUnicodeCategory(c) != System.Globalization.UnicodeCategory.NonSpacingMark)
                    sb.Append(c);
            return sb.ToString().Replace(" ", "").ToUpperInvariant();
        }
    }

    /// <summary>Équivalent de sky.Target.</summary>
    public class CelestialTarget
    {
        public readonly string Name;
        public readonly double RaDeg, DecDeg;
        public CelestialTarget(string name, double raDeg, double decDeg)
        { Name = name; RaDeg = raDeg; DecDeg = decDeg; }
    }
}
