using System.Collections;
using UnityEngine;
using StarSelector.Catalog;
using StarSelector.Render;
using StarSelector.Net;
using StarSelector.UI;

namespace StarSelector
{
    /// <summary>
    /// Point d'entrée de l'application VR. À placer sur un GameObject "App" de la scène.
    /// Orchestrent le chargement des catalogues, la construction de la voûte, le polling télescope.
    /// </summary>
    public class StarSelectorApp : MonoBehaviour
    {
        public Catalogs Catalogs;
        public Render.SkyDomeRenderer Sky;
        public TelescopeClient Telescope;
        public HudPanel Hud;

        [Tooltip("URL de l'API SkyHub (ou d'un pilote de monture).")]
        public string ApiBase = "http://localhost:8080/api";

        IEnumerator Start()
        {
            if (Telescope != null) { Telescope.Base = ApiBase; Telescope.StartPolling(); }

            Catalogs.OnInfo = msg => { if (Hud != null && Hud.StatusText != null) Hud.StatusText.text = msg; Debug.Log(msg); };
            yield return Catalogs.LoadAsync();

            Sky.Catalogs = Catalogs;
            Sky.Build();
            Sky.RefreshSolarSystem();

            // rafraîchit le système solaire chaque minute (positions lentes)
            InvokeRepeating(nameof(RefreshBodies), 60f, 60f);
        }

        void RefreshBodies() { if (Sky != null) Sky.RefreshSolarSystem(); }
    }
}
