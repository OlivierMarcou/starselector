using System;
using System.Collections;
using System.Text;
using UnityEngine;
using UnityEngine.Networking;

namespace StarSelector.Net
{
    /// <summary>
    /// Client REST vers SkyHub (ou un pilote de monture). Porté de sky.net.TelescopeClient.
    /// GET {base}/position toutes les 2 s ; POST {base}/goto et /sync.
    /// </summary>
    public class TelescopeClient : MonoBehaviour
    {
        public string Base = "http://localhost:8080/api";

        public bool Connected { get; private set; }
        public double Ra { get; private set; }
        public double Dec { get; private set; }
        public bool Tracking { get; private set; }
        public bool Aligned { get; private set; }
        public string MountName { get; private set; } = "—";

        [Serializable]
        class Position { public double ra; public double dec; public bool tracking; public bool aligned; public string name; }

        public void StartPolling() => StartCoroutine(PollLoop());

        IEnumerator PollLoop()
        {
            var wait = new WaitForSeconds(2f);
            while (true)
            {
                using (var req = UnityWebRequest.Get(Base + "/position"))
                {
                    req.timeout = 5;
                    yield return req.SendWebRequest();
                    if (req.result == UnityWebRequest.Result.Success)
                    {
                        try
                        {
                            var p = JsonUtility.FromJson<Position>(req.downloadHandler.text);
                            Ra = p.ra; Dec = p.dec; Tracking = p.tracking; Aligned = p.aligned;
                            MountName = string.IsNullOrEmpty(p.name) ? "monture" : p.name;
                            Connected = true;
                        }
                        catch { Connected = false; }
                    }
                    else Connected = false;
                }
                yield return wait;
            }
        }

        public void GotoTarget(double raDeg, double decDeg, string name, Action<bool> done)
            => StartCoroutine(Post("/goto", raDeg, decDeg, name, done));

        public void SyncTarget(double raDeg, double decDeg, string name, Action<bool> done)
            => StartCoroutine(Post("/sync", raDeg, decDeg, name, done));

        IEnumerator Post(string path, double raDeg, double decDeg, string name, Action<bool> done)
        {
            string json = "{\"ra\":" + raDeg.ToString(System.Globalization.CultureInfo.InvariantCulture)
                        + ",\"dec\":" + decDeg.ToString(System.Globalization.CultureInfo.InvariantCulture)
                        + ",\"name\":\"" + (name ?? "").Replace("\"", "") + "\"}";
            using var req = new UnityWebRequest(Base + path, "POST")
            {
                uploadHandler = new UploadHandlerRaw(Encoding.UTF8.GetBytes(json)),
                downloadHandler = new DownloadHandlerBuffer(),
                timeout = 5
            };
            req.SetRequestHeader("Content-Type", "application/json");
            yield return req.SendWebRequest();
            bool ok = req.result == UnityWebRequest.Result.Success;
            done?.Invoke(ok);
        }
    }
}
