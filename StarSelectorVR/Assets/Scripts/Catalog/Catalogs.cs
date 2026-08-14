using System;
using System.Collections;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using UnityEngine;
using UnityEngine.Networking;
using static StarSelector.Astro.AstroMath;

namespace StarSelector.Catalog
{
    /// <summary>
    /// Portage de sky.catalog.Catalogs. Charge Hipparcos (VizieR), OpenNGC et les lignes de
    /// constellations, via UnityWebRequest avec cache disque (Application.persistentDataPath/starselector).
    /// </summary>
    public class Catalogs : MonoBehaviour
    {
        static readonly string HIP_URL =
            "https://tapvizier.cds.unistra.fr/TAPVizieR/tap/sync?REQUEST=doQuery&LANG=ADQL&FORMAT=csv&QUERY=" +
            UnityWebRequest.EscapeURL("SELECT RAICRS,DEICRS,Vmag FROM \"I/239/hip_main\" WHERE Vmag IS NOT NULL");
        const string NGC_URL = "https://raw.githubusercontent.com/mattiaverga/OpenNGC/master/database_files/NGC.csv";
        const string ADD_URL = "https://raw.githubusercontent.com/mattiaverga/OpenNGC/master/database_files/addendum.csv";
        const string LINES_URL = "https://raw.githubusercontent.com/ofrohn/d3-celestial/master/data/constellations.lines.json";

        public class DSO
        {
            public string Name, Messier, Key, MKey;
            public List<string> Common;
            public int Type;          // 0 galaxie 1 glob 2 ouvert 3 nébuleuse 4 PN 5 autre
            public double Ra, Dec;     // rad
            public float Mag, MajAx;   // majAx arcmin
        }

        // étoiles (parallèles, en radians)
        public float[] StarRa = Array.Empty<float>(), StarDec = Array.Empty<float>(), StarMag = Array.Empty<float>();
        public int NStars;
        public readonly List<DSO> Dsos = new();
        public readonly List<double[][]> ConstLines = new();
        public bool Ready { get; private set; }

        public static readonly string[] NAMED_N = {
            "Sirius","Canopus","Arcturus","Vega","Capella","Rigel","Procyon","Achernar","Bételgeuse","Altaïr",
            "Aldébaran","Antarès","Spica","Pollux","Fomalhaut","Deneb","Régulus","Polaris","Castor","Mizar"};
        public static readonly double[] NAMED_RA = {101.2875,95.9879,213.9153,279.2347,79.1723,78.6345,114.8255,
            24.4285,88.7929,297.6959,68.9802,247.3519,201.2983,116.3290,344.4128,310.3580,152.0930,37.9546,113.6495,200.9814};
        public static readonly double[] NAMED_DE = {-16.7161,-52.6957,19.1824,38.7837,45.9980,-8.2016,5.2250,
            -57.2368,7.4071,8.8683,16.5093,-26.4320,-11.1613,28.0262,-29.6222,45.2803,11.9672,89.2641,31.8883,54.9254};
        public static readonly double[] NAMED_MG = {-1.46,-0.74,-0.05,0.03,0.08,0.13,0.34,0.46,0.50,0.76,
            0.86,1.06,0.97,1.14,1.16,1.25,1.40,1.98,1.58,2.23};

        string CacheDir => Path.Combine(Application.persistentDataPath, "starselector");

        public Action<string> OnInfo = _ => { };

        public IEnumerator LoadAsync()
        {
            Directory.CreateDirectory(CacheDir);
            OnInfo("Chargement Hipparcos…");
            yield return Download(HIP_URL, "hip.csv", csv => LoadHip(csv));
            OnInfo("Chargement OpenNGC (NGC/IC/Messier)…");
            yield return Download(NGC_URL, "ngc.csv", csv => LoadNgc(csv));
            yield return Download(ADD_URL, "addendum.csv", csv => LoadNgc(csv));
            yield return Download(LINES_URL, "constellations.lines.json", LoadLines);
            Ready = true;
            OnInfo($"{NStars} étoiles, {Dsos.Count} objets du ciel profond");
        }

        IEnumerator Download(string url, string file, Action<string> consume)
        {
            string path = Path.Combine(CacheDir, file);
            if (File.Exists(path))
            {
                consume(File.ReadAllText(path));
                yield break;
            }
            using var req = UnityWebRequest.Get(url);
            req.timeout = 60;
            yield return req.SendWebRequest();
            if (req.result == UnityWebRequest.Result.Success)
            {
                File.WriteAllText(path, req.downloadHandler.text);
                consume(req.downloadHandler.text);
            }
            else OnInfo($"Échec téléchargement {file} : {req.error}");
        }

        void LoadHip(string csv)
        {
            var lines = csv.Split('\n');
            var ra = new float[lines.Length]; var de = new float[lines.Length]; var mg = new float[lines.Length];
            int n = 0;
            foreach (var l in lines)
            {
                var c = l.Split(',');
                if (c.Length < 3) continue;
                if (float.TryParse(c[0].Trim(), NumberStyles.Float, CultureInfo.InvariantCulture, out float r) &&
                    float.TryParse(c[1].Trim(), NumberStyles.Float, CultureInfo.InvariantCulture, out float d) &&
                    float.TryParse(c[2].Trim(), NumberStyles.Float, CultureInfo.InvariantCulture, out float m))
                {
                    ra[n] = (float)(r * D2R); de[n] = (float)(d * D2R); mg[n] = m; n++;
                }
            }
            StarRa = ra; StarDec = de; StarMag = mg; NStars = n;
        }

        void LoadNgc(string csv)
        {
            var lines = csv.Split('\n');
            if (lines.Length < 2) return;
            var head = lines[0].Split(';');
            var h = new Dictionary<string, int>();
            for (int i = 0; i < head.Length; i++) h[head[i].Trim()] = i;
            int Idx(string k, int def) => h.TryGetValue(k, out int v) ? v : def;
            int iName = Idx("Name", 0), iType = Idx("Type", 1), iRa = Idx("RA", 2), iDec = Idx("Dec", 3);
            int iMaj = Idx("MajAx", 5), iB = Idx("B-Mag", 8), iV = Idx("V-Mag", 9), iM = Idx("M", 23), iCom = Idx("Common names", 28);

            for (int li = 1; li < lines.Length; li++)
            {
                var c = lines[li].Split(';');
                if (c.Length <= Math.Max(iDec, iType)) continue;
                string type = c[iType].Trim();
                if (type.Length == 0 || type == "Dup" || type == "NonEx") continue;
                double ra = ParseRa(c[iRa]), dec = ParseDec(c[iDec]);
                if (double.IsNaN(ra) || double.IsNaN(dec)) continue;
                var o = new DSO
                {
                    Name = Pretty(c[iName].Trim()),
                    Ra = ra, Dec = dec, Type = TypeOf(type),
                    Mag = Pf(c, iV, Pf(c, iB, 99)), MajAx = Pf(c, iMaj, 0)
                };
                string m = iM < c.Length ? c[iM].Trim() : "";
                if (m.Length > 0 && int.TryParse(m, out int mi)) { o.Messier = "M" + mi; o.MKey = o.Messier; }
                o.Key = Norm(o.Name);
                string com = iCom < c.Length ? c[iCom].Trim() : "";
                if (com.Length > 0)
                {
                    o.Common = new List<string>();
                    foreach (var s in com.Split(',')) o.Common.Add(Norm(s));
                }
                Dsos.Add(o);
            }
        }

        void LoadLines(string json)
        {
            // GeoJSON-like : on extrait les paires [ra,dec] de chaque "coordinates".
            // Parsing volontairement simple et robuste, pas besoin de désérialiseur complet.
            try
            {
                int idx = 0;
                while ((idx = json.IndexOf("\"coordinates\"", idx, StringComparison.Ordinal)) >= 0)
                {
                    int open = json.IndexOf('[', idx);
                    int depth = 0, end = open;
                    for (int i = open; i < json.Length; i++)
                    {
                        if (json[i] == '[') depth++;
                        else if (json[i] == ']') { depth--; if (depth == 0) { end = i; break; } }
                    }
                    string block = json.Substring(open, end - open + 1);
                    var pts = new List<double[]>();
                    foreach (var pair in ExtractPairs(block)) pts.Add(pair);
                    if (pts.Count > 1) ConstLines.Add(pts.ToArray());
                    idx = end + 1;
                }
            }
            catch { /* lignes de constellations optionnelles */ }
        }

        static IEnumerable<double[]> ExtractPairs(string block)
        {
            int i = 0;
            while (i < block.Length)
            {
                // cherche "[ nombre , nombre ]"
                int lb = block.IndexOf('[', i);
                if (lb < 0) yield break;
                int rb = block.IndexOf(']', lb);
                if (rb < 0) yield break;
                string inside = block.Substring(lb + 1, rb - lb - 1);
                var parts = inside.Split(',');
                if (parts.Length == 2 &&
                    double.TryParse(parts[0].Trim(), NumberStyles.Float, CultureInfo.InvariantCulture, out double ra) &&
                    double.TryParse(parts[1].Trim(), NumberStyles.Float, CultureInfo.InvariantCulture, out double dec))
                {
                    yield return new[] { ra * D2R, dec * D2R };
                }
                i = rb + 1;
            }
        }

        static float Pf(string[] c, int i, float def)
        {
            if (i >= c.Length || string.IsNullOrWhiteSpace(c[i])) return def;
            return float.TryParse(c[i].Trim(), NumberStyles.Float, CultureInfo.InvariantCulture, out float v) ? v : def;
        }

        static double ParseRa(string s)
        {
            try
            {
                var p = s.Trim().Split(':');
                return (double.Parse(p[0], CultureInfo.InvariantCulture)
                      + double.Parse(p[1], CultureInfo.InvariantCulture) / 60
                      + double.Parse(p[2], CultureInfo.InvariantCulture) / 3600) * 15 * D2R;
            }
            catch { return double.NaN; }
        }

        static double ParseDec(string s)
        {
            try
            {
                s = s.Trim();
                int sg = s.StartsWith("-") ? -1 : 1;
                var p = s.Replace("+", "").Replace("-", "").Split(':');
                return sg * (double.Parse(p[0], CultureInfo.InvariantCulture)
                           + double.Parse(p[1], CultureInfo.InvariantCulture) / 60
                           + double.Parse(p[2], CultureInfo.InvariantCulture) / 3600) * D2R;
            }
            catch { return double.NaN; }
        }

        static string Pretty(string n)
        {
            if (n.StartsWith("NGC")) return "NGC " + n.Substring(3).TrimStart('0');
            if (n.StartsWith("IC")) return "IC " + n.Substring(2).TrimStart('0');
            return n;
        }

        static int TypeOf(string t)
        {
            if (t.StartsWith("G") && !t.StartsWith("GCl")) return 0;
            if (t == "GCl") return 1;
            if (t == "OCl") return 2;
            if (t == "PN") return 4;
            if (t is "Neb" or "HII" or "EmN" or "RfN" or "SNR" or "Cl+N" or "DrkN") return 3;
            return 5;
        }

        public static string Norm(string s)
        {
            var d = s.Normalize(NormalizationForm.FormD);
            var sb = new System.Text.StringBuilder();
            foreach (var ch in d)
                if (CharUnicodeInfo.GetUnicodeCategory(ch) != UnicodeCategory.NonSpacingMark)
                    sb.Append(ch);
            return sb.ToString().Replace(" ", "").ToUpperInvariant();
        }

        /// <summary>Recherche par nom (étoiles nommées, Messier, NGC/IC, noms communs).</summary>
        public Astro.CelestialTarget Find(string q)
        {
            string n = Norm(q);
            for (int i = 0; i < NAMED_N.Length; i++)
                if (Norm(NAMED_N[i]) == n) return new Astro.CelestialTarget(NAMED_N[i], NAMED_RA[i], NAMED_DE[i]);
            foreach (var o in Dsos)
                if (o.MKey != null && Norm(o.Messier) == n) return Dso(o);
            foreach (var o in Dsos)
                if (o.Key == n || (o.Common != null && o.Common.Contains(n))) return Dso(o);
            foreach (var o in Dsos)
                if (o.Key.Contains(n)) return Dso(o);
            return null;
        }

        static Astro.CelestialTarget Dso(DSO o)
            => new(o.Messier ?? o.Name, o.Ra * R2D, o.Dec * R2D);
    }
}
