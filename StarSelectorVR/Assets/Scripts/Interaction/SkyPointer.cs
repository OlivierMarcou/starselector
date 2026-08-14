using System;
using UnityEngine;
using StarSelector.Render;

namespace StarSelector.Interaction
{
    /// <summary>
    /// Pointe la voûte avec un contrôleur : trouve le pickable le plus proche du rayon,
    /// le surligne, et expose la sélection. Le déclenchement GOTO/SYNC est géré par l'UI.
    /// Compatible avec n'importe quel transform de contrôleur (assigné dans l'inspecteur).
    /// </summary>
    public class SkyPointer : MonoBehaviour
    {
        public Transform RayOrigin;          // contrôleur droit (ou main)
        public SkyDomeRenderer Sky;
        public LineRenderer RayVisual;       // trait du pointeur
        public float MaxAngleDeg = 2.5f;     // tolérance angulaire de sélection
        public float RayLength = 100f;

        public SkyDomeRenderer.Pickable? Hovered { get; private set; }
        public SkyDomeRenderer.Pickable? Selected { get; private set; }
        public event Action<SkyDomeRenderer.Pickable?> OnSelectionChanged;

        GameObject _marker;

        void Start()
        {
            _marker = GameObject.CreatePrimitive(PrimitiveType.Sphere);
            Destroy(_marker.GetComponent<Collider>());
            _marker.name = "SelectionMarker";
            _marker.transform.localScale = Vector3.one * 3f;
            var mr = _marker.GetComponent<MeshRenderer>();
            mr.material = new Material(Shader.Find("Unlit/Color")) { color = new Color(0.7f, 0.4f, 1f, 1f) };
            _marker.SetActive(false);
        }

        void Update()
        {
            if (RayOrigin == null || Sky == null) return;

            Vector3 o = RayOrigin.position, dir = RayOrigin.forward;
            if (RayVisual != null)
            {
                RayVisual.useWorldSpace = true;
                RayVisual.positionCount = 2;
                RayVisual.SetPosition(0, o);
                RayVisual.SetPosition(1, o + dir * RayLength);
            }

            // pickable le plus proche du rayon, en angle
            float best = MaxAngleDeg;
            SkyDomeRenderer.Pickable? hit = null;
            foreach (var p in Sky.Pickables)
            {
                Vector3 v = (p.WorldPos - o).normalized;
                float ang = Vector3.Angle(dir, v);
                if (ang < best) { best = ang; hit = p; }
            }
            Hovered = hit;

            // déclenchement de sélection : bouton principal du contrôleur (mappé via Input System ou OVR)
            if (hit.HasValue && SelectPressed())
            {
                Selected = hit;
                _marker.transform.position = hit.Value.WorldPos;
                _marker.SetActive(true);
                OnSelectionChanged?.Invoke(Selected);
            }
        }

        /// <summary>
        /// À adapter à votre couplage d'entrée. Par défaut on lit le trigger via le bouton
        /// "Fire1" / le déclencheur principal. Avec le XR Interaction Toolkit, on relie plutôt
        /// une InputActionReference (voir VRInput) ; cette méthode est alors surchargée par l'UI.
        /// </summary>
        public Func<bool> SelectPressedOverride;
        bool SelectPressed()
            => SelectPressedOverride != null ? SelectPressedOverride() : Input.GetButtonDown("Fire1");

        public void ClearSelection()
        {
            Selected = null;
            _marker.SetActive(false);
            OnSelectionChanged?.Invoke(null);
        }
    }
}
