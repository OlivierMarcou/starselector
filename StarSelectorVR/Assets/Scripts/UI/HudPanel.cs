using UnityEngine;
using UnityEngine.UI;
using StarSelector.Render;
using StarSelector.Net;
using StarSelector.Interaction;
using StarSelector.Astro;

namespace StarSelector.UI
{
    /// <summary>
    /// Panneau d'information world-space (Canvas en World Space, attaché au poignet gauche).
    /// Affiche la sélection, l'état du télescope, le curseur de magnitude et les boutons GOTO/SYNC.
    /// Les références UI sont assignées dans l'inspecteur (voir README pour le montage de la scène).
    /// </summary>
    public class HudPanel : MonoBehaviour
    {
        public SkyPointer Pointer;
        public TelescopeClient Telescope;
        public SkyDomeRenderer Sky;

        [Header("Textes")]
        public Text SelectionText;
        public Text TelescopeText;
        public Text StatusText;

        [Header("Contrôles")]
        public Slider MagSlider;          // 6.0 .. 16.0
        public Button GotoButton;
        public Button SyncButton;
        public Button ClearButton;

        void Start()
        {
            if (Pointer != null) Pointer.OnSelectionChanged += OnSelection;

            if (MagSlider != null)
            {
                MagSlider.minValue = 6f; MagSlider.maxValue = 16f; MagSlider.value = Sky != null ? Sky.MagLimit : 6.5f;
                MagSlider.onValueChanged.AddListener(v =>
                {
                    if (Sky != null) Sky.SetMagLimit(v);
                    SetStatus($"Magnitude limite : {v:0.0}");
                });
            }
            if (GotoButton != null) { GotoButton.onClick.AddListener(DoGoto); GotoButton.interactable = false; }
            if (SyncButton != null) { SyncButton.onClick.AddListener(DoSync); SyncButton.interactable = false; }
            if (ClearButton != null) ClearButton.onClick.AddListener(() => Pointer.ClearSelection());

            OnSelection(null);
        }

        void Update()
        {
            if (Telescope == null || TelescopeText == null) return;
            TelescopeText.text = Telescope.Connected
                ? $"\ud83d\udd2d {Telescope.MountName}\n{AstroMath.RaStr(Telescope.Ra)}  {AstroMath.DecStr(Telescope.Dec)}\n"
                  + (Telescope.Tracking ? "suivi actif" : "suivi arrêté")
                  + (Telescope.Aligned ? ", alignée" : ", non alignée")
                : "\ud83d\udd2d télescope déconnecté";
        }

        void OnSelection(SkyDomeRenderer.Pickable? sel)
        {
            bool has = sel.HasValue;
            if (GotoButton != null) GotoButton.interactable = has;
            if (SyncButton != null) SyncButton.interactable = has;
            if (SelectionText != null)
                SelectionText.text = has
                    ? $"{sel.Value.Name}\n{AstroMath.RaStr(sel.Value.RaDeg)}  {AstroMath.DecStr(sel.Value.DecDeg)}\n({sel.Value.Kind})"
                    : "Aucune sélection\nVisez un astre et appuyez sur la gâchette";
        }

        void DoGoto()
        {
            if (!Pointer.Selected.HasValue) return;
            var s = Pointer.Selected.Value;
            SetStatus($"GOTO {s.Name}…");
            Telescope.GotoTarget(s.RaDeg, s.DecDeg, s.Name,
                ok => SetStatus(ok ? $"GOTO envoyé : {s.Name}" : "Échec GOTO (SkyHub injoignable)"));
        }

        void DoSync()
        {
            if (!Pointer.Selected.HasValue) return;
            var s = Pointer.Selected.Value;
            SetStatus($"SYNC {s.Name}…");
            Telescope.SyncTarget(s.RaDeg, s.DecDeg, s.Name,
                ok => SetStatus(ok ? $"SYNC effectué : {s.Name}" : "Échec SYNC (SkyHub injoignable)"));
        }

        void SetStatus(string s) { if (StatusText != null) StatusText.text = s; }
    }
}
