using System.Collections.Generic;
using UnityEngine;
using StarSelector.Astro;
using StarSelector.Catalog;
using static StarSelector.Astro.AstroMath;

namespace StarSelector.Render
{
    /// <summary>
    /// Construit la voûte céleste autour du spectateur : étoiles (mesh de points unique),
    /// objets du ciel profond, lignes de constellations, et corps du système solaire (mis à jour).
    /// Le spectateur est au centre ; tout est projeté sur une sphère de rayon SkyRadius.
    /// </summary>
    public class SkyDomeRenderer : MonoBehaviour
    {
        public float SkyRadius = 100f;
        public float MagLimit = 6.5f;
        public Material StarMaterial;        // shader points/unlit additif
        public Material LineMaterial;
        public Material BillboardMaterial;   // unlit, texturé (halo)
        public Catalogs Catalogs;
        public SolarSystem Solar = new();

        Mesh _starMesh;
        GameObject _starObj;
        readonly List<GameObject> _dsoObjs = new();
        readonly List<GameObject> _bodyObjs = new();
        readonly List<LineRenderer> _constLines = new();
        bool _built;

        public struct Pickable
        {
            public string Name;
            public double RaDeg, DecDeg;
            public Vector3 WorldPos;
            public string Kind;     // star, dso, planet, moon, sun, comet, asteroid
        }
        public readonly List<Pickable> Pickables = new();

        public void Build()
        {
            BuildStars();
            BuildDsos();
            BuildConstellations();
            _built = true;
        }

        void BuildStars()
        {
            int n = 0;
            for (int i = 0; i < Catalogs.NStars; i++)
                if (Catalogs.StarMag[i] <= MagLimit) n++;

            var verts = new Vector3[n];
            var colors = new Color[n];
            var indices = new int[n];
            int k = 0;
            for (int i = 0; i < Catalogs.NStars; i++)
            {
                float mag = Catalogs.StarMag[i];
                if (mag > MagLimit) continue;
                double raDeg = Catalogs.StarRa[i] * R2D, decDeg = Catalogs.StarDec[i] * R2D;
                verts[k] = ToCelestial(raDeg, decDeg, SkyRadius);
                float b = Mathf.Clamp01((MagLimit - mag) / MagLimit);
                colors[k] = new Color(0.8f + 0.2f * b, 0.85f + 0.15f * b, 1f, 1f) * (0.4f + 0.6f * b);
                indices[k] = k;
                k++;
            }

            _starMesh = new Mesh { indexFormat = UnityEngine.Rendering.IndexFormat.UInt32 };
            _starMesh.vertices = verts;
            _starMesh.colors = colors;
            _starMesh.SetIndices(indices, MeshTopology.Points, 0);
            _starMesh.RecalculateBounds();

            _starObj = new GameObject("Stars");
            _starObj.transform.SetParent(transform, false);
            _starObj.AddComponent<MeshFilter>().sharedMesh = _starMesh;
            var mr = _starObj.AddComponent<MeshRenderer>();
            mr.sharedMaterial = StarMaterial;
            mr.shadowCastingMode = UnityEngine.Rendering.ShadowCastingMode.Off;
            mr.receiveShadows = false;
        }

        void BuildDsos()
        {
            foreach (var o in Catalogs.Dsos)
            {
                if (o.Mag > MagLimit + 4) continue;   // DSO un peu plus permissif
                Vector3 pos = ToCelestial(o.Ra * R2D, o.Dec * R2D, SkyRadius);
                var go = MakeBillboard(o.Messier ?? o.Name, pos, DsoColor(o.Type), 1.6f);
                _dsoObjs.Add(go);
                Pickables.Add(new Pickable
                {
                    Name = o.Messier ?? o.Name, RaDeg = o.Ra * R2D, DecDeg = o.Dec * R2D,
                    WorldPos = pos, Kind = "dso"
                });
            }
        }

        void BuildConstellations()
        {
            foreach (var seg in Catalogs.ConstLines)
            {
                var go = new GameObject("ConstLine");
                go.transform.SetParent(transform, false);
                var lr = go.AddComponent<LineRenderer>();
                lr.material = LineMaterial;
                lr.widthMultiplier = 0.15f;
                lr.useWorldSpace = false;
                lr.positionCount = seg.Length;
                lr.numCapVertices = 0;
                var col = new Color(0.3f, 0.5f, 0.8f, 0.4f);
                lr.startColor = lr.endColor = col;
                for (int i = 0; i < seg.Length; i++)
                    lr.SetPosition(i, ToCelestial(seg[i][0] * R2D, seg[i][1] * R2D, SkyRadius * 0.99f));
                _constLines.Add(lr);
            }
        }

        /// <summary>Met à jour planètes/Lune/Soleil (positions lentes ; appel ~1 Hz suffit).</summary>
        public void RefreshSolarSystem()
        {
            foreach (var go in _bodyObjs) Destroy(go);
            _bodyObjs.Clear();
            Pickables.RemoveAll(p => p.Kind is "planet" or "moon" or "sun" or "comet" or "asteroid");

            foreach (var b in Solar.Bodies())
            {
                Vector3 pos = ToCelestial(b.RaDeg, b.DecDeg, SkyRadius);
                float size = b.Type switch { "sun" => 5f, "moon" => 5f, "planet" => 2.5f, _ => 1.8f };
                var go = MakeBillboard(b.Name, pos, b.Rgb == Color.black ? Color.white : b.Rgb, size);
                _bodyObjs.Add(go);
                Pickables.Add(new Pickable
                {
                    Name = b.Name, RaDeg = b.RaDeg, DecDeg = b.DecDeg, WorldPos = pos, Kind = b.Type
                });
            }
        }

        GameObject MakeBillboard(string name, Vector3 pos, Color color, float size)
        {
            var go = GameObject.CreatePrimitive(PrimitiveType.Quad);
            Destroy(go.GetComponent<Collider>());
            go.name = name;
            go.transform.SetParent(transform, false);
            go.transform.localPosition = pos;
            go.transform.localScale = Vector3.one * size;
            var mr = go.GetComponent<MeshRenderer>();
            mr.sharedMaterial = new Material(BillboardMaterial) { color = color };
            mr.shadowCastingMode = UnityEngine.Rendering.ShadowCastingMode.Off;
            go.AddComponent<Billboard>();
            return go;
        }

        static Color DsoColor(int type) => type switch
        {
            0 => new Color(1f, 0.7f, 0.7f),    // galaxie
            1 => new Color(1f, 0.9f, 0.6f),    // amas globulaire
            2 => new Color(0.7f, 0.9f, 1f),    // amas ouvert
            3 => new Color(0.6f, 1f, 0.7f),    // nébuleuse
            4 => new Color(0.7f, 1f, 1f),      // néb. planétaire
            _ => Color.gray
        };

        public void SetMagLimit(float mag)
        {
            MagLimit = mag;
            if (!_built) return;
            // reconstruit les étoiles et DSO (rapide : un seul mesh + billboards)
            if (_starObj) Destroy(_starObj);
            foreach (var d in _dsoObjs) Destroy(d);
            _dsoObjs.Clear();
            Pickables.RemoveAll(p => p.Kind == "dso");
            BuildStars();
            BuildDsos();
        }
    }

    /// <summary>Oriente un quad vers la caméra (billboard) chaque frame.</summary>
    public class Billboard : MonoBehaviour
    {
        Transform _cam;
        void Start() { if (Camera.main) _cam = Camera.main.transform; }
        void LateUpdate()
        {
            if (_cam == null) { if (Camera.main) _cam = Camera.main.transform; else return; }
            transform.rotation = Quaternion.LookRotation(transform.position - _cam.position);
        }
    }
}
