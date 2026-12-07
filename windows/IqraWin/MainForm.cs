using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace IqraWin
{
    /// <summary>
    /// Fenêtre de Takbira : la page (scellée, déchiffrée en mémoire) est servie à WebView2 sous une adresse
    /// https virtuelle. C'est un « contexte sécurisé » : la position GPS, le micro et le stockage hors ligne
    /// fonctionnent comme dans un navigateur, sans qu'aucun fichier de la page n'existe sur le disque.
    /// </summary>
    internal sealed class MainForm : Form
    {
        internal const string Host = "appassets.iqra.example";
        private const string Origin = "https://" + Host + "/";

        /// <summary>Sites que la page peut lire par l'exe (comme le pont Android : hisnulmuslim.com n'existe qu'en http).</summary>
        private static readonly string[] NetHosts = { "www.hisnulmuslim.com", "hisnulmuslim.com", "opendua.hdfund.org", "api.opendua.org", "www.mp3quran.net", "mp3quran.net",
            "www.youtube.com", "vimeo.com", "www.dailymotion.com" };   // V2 25 : titres des vidéos (oEmbed)
        private static readonly HttpClient Http = CreateHttp();

        private readonly WebView2 web = new WebView2();
        private readonly string dataDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Takbira");
        private CoreWebView2Environment env;
        private byte[] page;
        private string pagePrint = "";
        private bool fullScreen;
        private bool elemFullScreen;   // V2 25 : plein écran demandé par une vidéo
        private FormWindowState prevState;
        private Rectangle prevBounds;

        internal MainForm()
        {
            MigrateOldData();
            Text = "Takbira";
            Icon = LoadIcon();
            BackColor = Color.FromArgb(0x07, 0x1A, 0x14);
            AutoScaleMode = AutoScaleMode.None;
            StartPosition = FormStartPosition.Manual;
            web.Dock = DockStyle.Fill;
            web.DefaultBackgroundColor = BackColor;
            Controls.Add(web);
            RestoreWindow();
            Load += OnFormLoad;
            FormClosing += (s, e) => SaveWindow();
        }

        /// <summary>V2 26 : Takbira devient Takbira. Au premier lancement, la progression de l'ancien dossier
        /// %LOCALAPPDATA%\Iqra est reprise (déplacée) si le nouveau dossier n'existe pas encore.</summary>
        private void MigrateOldData()
        {
            try
            {
                string old = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Iqra");
                if (!Directory.Exists(dataDir) && Directory.Exists(old)) Directory.Move(old, dataDir);
            }
            catch { /* ancienne appli encore ouverte ou dossier verrouillé : on repart d'un dossier neuf */ }
        }

        /* ------------------------------------------------------------------ démarrage */

        private async void OnFormLoad(object sender, EventArgs e)
        {
            try
            {
                page = Seal.Open();
                using (var sha = SHA256.Create())
                    pagePrint = Fingerprint(sha.ComputeHash(page));
            }
            catch (Exception ex)
            {
                Fatal("Cette copie de Takbira est endommagée ou a été modifiée : elle ne peut pas s'ouvrir.\n\n" +
                      "Réinstalle Takbira depuis sa source officielle.\n\n(" + ex.Message + ")");
                return;
            }

            try
            {
                Directory.CreateDirectory(dataDir);
                env = await CoreWebView2Environment.CreateAsync(null, Path.Combine(dataDir, "WebView2"));
                await web.EnsureCoreWebView2Async(env);
            }
            catch (WebView2RuntimeNotFoundException)
            {
                var r = MessageBox.Show(this,
                    "Takbira utilise le composant gratuit Microsoft Edge WebView2, absent de ce PC.\n\n" +
                    "Ouvrir la page de téléchargement de Microsoft ?",
                    "Takbira", MessageBoxButtons.YesNo, MessageBoxIcon.Information);
                if (r == DialogResult.Yes) OpenExternal("https://go.microsoft.com/fwlink/p/?LinkId=2124703");
                Close();
                return;
            }
            catch (Exception ex)
            {
                Fatal("Impossible de démarrer l'affichage de Takbira.\n\n" + ex.Message);
                return;
            }

            var core = web.CoreWebView2;
            var st = core.Settings;
            st.AreDevToolsEnabled = false;
            st.AreDefaultContextMenusEnabled = false;
            st.IsStatusBarEnabled = false;
            st.AreBrowserAcceleratorKeysEnabled = false;
            st.IsPasswordAutosaveEnabled = false;
            st.IsGeneralAutofillEnabled = false;
            st.AreHostObjectsAllowed = false;
            st.IsZoomControlEnabled = true;

            core.AddWebResourceRequestedFilter(Origin + "*", CoreWebView2WebResourceContext.All);
            core.WebResourceRequested += OnResource;
            core.PermissionRequested += OnPermission;
            core.NewWindowRequested += OnNewWindow;
            core.NavigationStarting += OnNavigating;
            core.WebMessageReceived += OnMessage;
            core.ProcessFailed += OnProcessFailed;
            // V2 25 : le bouton plein écran d'une vidéo (lecteur, YouTube) met toute la fenêtre en plein écran
            core.ContainsFullScreenElementChanged += (s2, e2) =>
            {
                if (core.ContainsFullScreenElement && !fullScreen) { ToggleFullScreen(); elemFullScreen = true; }
                else if (!core.ContainsFullScreenElement && elemFullScreen) { if (fullScreen) ToggleFullScreen(); elemFullScreen = false; }
            };
            await core.AddScriptToExecuteOnDocumentCreatedAsync(BridgeScript());
            core.Navigate(Origin + "index.html");
        }

        private void Fatal(string message)
        {
            MessageBox.Show(this, message, "Takbira", MessageBoxButtons.OK, MessageBoxIcon.Error);
            Close();
        }

        /* ------------------------------------------------------------------ contenus servis par l'exe */

        private void OnResource(object sender, CoreWebView2WebResourceRequestedEventArgs e)
        {
            string path;
            try { path = new Uri(e.Request.Uri).AbsolutePath; } catch { path = ""; }

            if (path == "/" || path == "/index.html")
            {
                e.Response = env.CreateWebResourceResponse(new MemoryStream(page, false), 200, "OK",
                    "Content-Type: text/html; charset=utf-8\r\nCache-Control: no-store");
                return;
            }
            if (path.StartsWith("/fonts/", StringComparison.Ordinal) && path.EndsWith(".woff2", StringComparison.Ordinal))
            {
                var s = Assembly.GetExecutingAssembly().GetManifestResourceStream(path.Substring(1));
                if (s != null)
                {
                    e.Response = env.CreateWebResourceResponse(s, 200, "OK",
                        "Content-Type: font/woff2\r\nCache-Control: max-age=31536000");
                    return;
                }
            }
            e.Response = env.CreateWebResourceResponse(null, 404, "Not Found", "Content-Type: text/plain");
        }

        /* ------------------------------------------------------------------ autorisations et liens */

        private void OnPermission(object sender, CoreWebView2PermissionRequestedEventArgs e)
        {
            // La page ne les demande qu'après un geste de l'utilisateur (« Ma position », Récitation, rappels).
            // Windows garde le dernier mot : Paramètres › Confidentialité › Localisation / Microphone.
            bool ours = e.Uri != null && e.Uri.StartsWith(Origin, StringComparison.OrdinalIgnoreCase);
            var k = e.PermissionKind;
            bool wanted = k == CoreWebView2PermissionKind.Geolocation || k == CoreWebView2PermissionKind.Microphone
                       || k == CoreWebView2PermissionKind.Notifications || k == CoreWebView2PermissionKind.ClipboardRead;
            e.State = ours && wanted ? CoreWebView2PermissionState.Allow : CoreWebView2PermissionState.Deny;
        }

        private void OnNewWindow(object sender, CoreWebView2NewWindowRequestedEventArgs e)
        {
            e.Handled = true;           // pas de seconde fenêtre : le lien s'ouvre dans le navigateur par défaut
            OpenExternal(e.Uri);
        }

        private void OnNavigating(object sender, CoreWebView2NavigationStartingEventArgs e)
        {
            string u = e.Uri ?? "";
            if (u.StartsWith(Origin, StringComparison.OrdinalIgnoreCase) || u.StartsWith("about:", StringComparison.OrdinalIgnoreCase)) return;
            e.Cancel = true;            // l'appli ne quitte jamais sa propre page
            OpenExternal(u);
        }

        private static void OpenExternal(string url)
        {
            Uri u;
            if (!Uri.TryCreate(url, UriKind.Absolute, out u)) return;
            if (u.Scheme != Uri.UriSchemeHttps && u.Scheme != Uri.UriSchemeHttp && u.Scheme != Uri.UriSchemeMailto) return;
            try { Process.Start(new ProcessStartInfo(u.AbsoluteUri) { UseShellExecute = true }); } catch { }
        }

        private void OnProcessFailed(object sender, CoreWebView2ProcessFailedEventArgs e)
        {
            if (e.ProcessFailedKind == CoreWebView2ProcessFailedKind.RenderProcessExited)
                try { web.CoreWebView2.Reload(); } catch { }
        }

        /* ------------------------------------------------------------------ pont avec la page (bridge.js) */

        private string BridgeScript()
        {
            string js;
            using (var s = Assembly.GetExecutingAssembly().GetManifestResourceStream("bridge.js"))
            using (var r = new StreamReader(s, Encoding.UTF8))
                js = r.ReadToEnd();
            var attr = Assembly.GetExecutingAssembly().GetCustomAttribute<AssemblyInformationalVersionAttribute>();
            string exe = attr != null ? attr.InformationalVersion : "";
            string info = "{\"platform\":\"windows\",\"sealed\":true,\"ok\":true,\"cert\":" + Js(pagePrint) + ",\"exe\":" + Js(exe)
                        + ",\"data\":" + Js(dataDir) + ",\"web\":" + Js(Path.Combine(dataDir, "WebView2")) + "}";
            return js.Replace("\"__IQRAWIN_INFO__\"", Js(info));
        }

        private async void OnMessage(object sender, CoreWebView2WebMessageReceivedEventArgs e)
        {
            string m;
            try { m = e.TryGetWebMessageAsString(); } catch { return; }
            if (string.IsNullOrEmpty(m) || e.Source == null || !e.Source.StartsWith(Origin, StringComparison.OrdinalIgnoreCase)) return;
            var p = m.Split(new[] { '\n' }, 3);
            switch (p[0])
            {
                case "open":
                    if (p.Length > 1) OpenExternal(p[1]);
                    break;
                case "fs":
                    ToggleFullScreen();
                    break;
                case "opendir":
                    try { Process.Start(new ProcessStartInfo("explorer.exe", "\"" + dataDir + "\"") { UseShellExecute = true }); } catch { }
                    break;
                case "bars":
                    if (p.Length > 2) SetBars(p[1], p[2] == "1");
                    break;
                case "net":
                    if (p.Length > 2) await NetGet(p[1], p[2]);
                    break;
            }
        }

        /* ------------------------------------------------------------------ lecture d'une page (Invocations) */

        private static bool NetAllowed(Uri u)
        {
            if (u.Scheme != Uri.UriSchemeHttp && u.Scheme != Uri.UriSchemeHttps) return false;
            return Array.IndexOf(NetHosts, u.Host.ToLowerInvariant()) >= 0;
        }

        /// <summary>Répond par window.__netCb(id, ok, code, texte). Code -2 : site refusé, -1 : erreur réseau.</summary>
        private async Task NetGet(string id, string url)
        {
            int code;
            string text = "";
            try
            {
                Uri u;
                if (!Uri.TryCreate(url, UriKind.Absolute, out u)) code = -2;
                else
                {
                    var r = await NetFetch(u);
                    code = r.Key;
                    text = r.Value;
                }
            }
            catch
            {
                code = -1;
                text = "";
            }
            bool ok = code >= 200 && code <= 299;
            string js = "window.__netCb && window.__netCb(" + Js(id) + "," + (ok ? "true" : "false") + "," + code + "," + Js(text) + ")";
            try { await web.CoreWebView2.ExecuteScriptAsync(js); } catch { }
        }

        /// <summary>Suit au plus 4 redirections, chacune vérifiée dans la liste des sites autorisés.</summary>
        private static async Task<KeyValuePair<int, string>> NetFetch(Uri u)
        {
            for (int hops = 0; ; hops++)
            {
                if (!NetAllowed(u)) return new KeyValuePair<int, string>(-2, "");
                using (var req = new HttpRequestMessage(HttpMethod.Get, u))
                {
                    req.Headers.TryAddWithoutValidation("Accept", "text/html,application/json;q=0.9,*/*;q=0.5");
                    using (var res = await Http.SendAsync(req, HttpCompletionOption.ResponseHeadersRead))
                    {
                        int code = (int)res.StatusCode;
                        if (code >= 300 && code <= 399)
                        {
                            var loc = res.Headers.Location;
                            if (loc == null || hops >= 4) return new KeyValuePair<int, string>(code, "");
                            u = loc.IsAbsoluteUri ? loc : new Uri(u, loc);
                            continue;
                        }
                        if (code < 200 || code > 299) return new KeyValuePair<int, string>(code, "");
                        byte[] bytes;
                        using (var s = await res.Content.ReadAsStreamAsync())
                        using (var ms = new MemoryStream())
                        {
                            var buf = new byte[16384];
                            int n;
                            while ((n = await s.ReadAsync(buf, 0, buf.Length)) > 0)
                            {
                                ms.Write(buf, 0, n);
                                if (ms.Length > 4 * 1024 * 1024) break;
                            }
                            bytes = ms.ToArray();
                        }
                        string ct = res.Content.Headers.ContentType != null ? res.Content.Headers.ContentType.ToString() : "";
                        return new KeyValuePair<int, string>(code, NetDecode(bytes, ct));
                    }
                }
            }
        }

        private static HttpClient CreateHttp()
        {
            try { ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12; } catch { }
            var h = new HttpClientHandler
            {
                AllowAutoRedirect = false,
                AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate
            };
            var c = new HttpClient(h) { Timeout = TimeSpan.FromSeconds(40) };
            c.DefaultRequestHeaders.TryAddWithoutValidation("User-Agent", "Takbira-Windows");
            return c;
        }

        private static Encoding EncodingOf(string name)
        {
            if (string.IsNullOrWhiteSpace(name)) return null;
            try { return Encoding.GetEncoding(name.Trim().Trim('"', '\'')); } catch { return null; }
        }

        private static bool IsUtf8(byte[] b)
        {
            try { new UTF8Encoding(false, true).GetString(b); return true; } catch { return false; }
        }

        /// <summary>Encodage : en-tête, puis balise meta, puis essai UTF-8 ; « latin » annoncé = windows-1252.</summary>
        private static string NetDecode(byte[] b, string contentType)
        {
            var m = Regex.Match(contentType ?? "", @"charset=([\w-]+)", RegexOptions.IgnoreCase);
            Encoding cs = m.Success ? EncodingOf(m.Groups[1].Value) : null;
            if (cs == null)
            {
                string head = Encoding.GetEncoding(28591).GetString(b, 0, Math.Min(b.Length, 4096));
                var m2 = Regex.Match(head, "charset\\s*=\\s*[\"']?([\\w-]+)", RegexOptions.IgnoreCase);
                if (m2.Success) cs = EncodingOf(m2.Groups[1].Value);
            }
            bool utf8 = IsUtf8(b);
            if (cs == null) cs = utf8 ? Encoding.UTF8 : (EncodingOf("windows-1252") ?? Encoding.GetEncoding(28591));
            if (cs.CodePage == 28591 || cs.CodePage == 20127) cs = EncodingOf("windows-1252") ?? cs;
            if (cs.CodePage != 65001 && utf8 && HasHighBytes(b)) cs = Encoding.UTF8;   // annoncé en latin, écrit en UTF-8
            return cs.GetString(b);
        }

        private static bool HasHighBytes(byte[] b)
        {
            foreach (var x in b) if (x >= 0x80) return true;
            return false;
        }

        /* ------------------------------------------------------------------ fenêtre */

        private Icon LoadIcon()
        {
            try
            {
                var s = Assembly.GetExecutingAssembly().GetManifestResourceStream("app.ico");
                if (s != null) using (s) return new Icon(s);
            }
            catch { }
            try { return Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { return null; }
        }

        /// <summary>Couleur et thème clair/sombre de la barre de titre, envoyés par la page à chaque changement de thème.</summary>
        private void SetBars(string bg, bool light)
        {
            try
            {
                var c = ColorTranslator.FromHtml(bg);
                BackColor = c;
                web.DefaultBackgroundColor = c;
                ApplyTitleBar(c, light);
            }
            catch { }
        }

        private void ApplyTitleBar(Color c, bool light)
        {
            if (!IsHandleCreated) return;
            int dark = light ? 0 : 1;
            NativeMethods.DwmSetWindowAttribute(Handle, 20, ref dark, 4);      // barre sombre (Windows 10 20H1 et suivants)
            int rgb = c.R | (c.G << 8) | (c.B << 16);
            NativeMethods.DwmSetWindowAttribute(Handle, 35, ref rgb, 4);       // couleur de la barre (Windows 11)
        }

        protected override void OnHandleCreated(EventArgs e)
        {
            base.OnHandleCreated(e);
            try { ApplyTitleBar(BackColor, false); } catch { }
        }

        private void ToggleFullScreen()
        {
            if (!fullScreen)
            {
                prevState = WindowState;
                if (WindowState == FormWindowState.Maximized) WindowState = FormWindowState.Normal;
                prevBounds = Bounds;
                FormBorderStyle = FormBorderStyle.None;
                Bounds = Screen.FromControl(this).Bounds;
                fullScreen = true;
            }
            else
            {
                FormBorderStyle = FormBorderStyle.Sizable;
                Bounds = prevBounds;
                WindowState = prevState;
                fullScreen = false;
            }
        }

        private string WindowFile
        {
            get { return Path.Combine(dataDir, "fenetre.txt"); }
        }

        private void RestoreWindow()
        {
            float k = DeviceDpi / 96f;
            MinimumSize = new Size((int)(380 * k), (int)(560 * k));
            var wa = Screen.PrimaryScreen.WorkingArea;
            int w = Math.Min((int)(1100 * k), wa.Width - 40), h = Math.Min((int)(820 * k), wa.Height - 40);
            Bounds = new Rectangle(wa.Left + (wa.Width - w) / 2, wa.Top + (wa.Height - h) / 2, w, h);
            try
            {
                var p = File.ReadAllText(WindowFile).Split(',');
                var r = new Rectangle(int.Parse(p[0]), int.Parse(p[1]), int.Parse(p[2]), int.Parse(p[3]));
                bool visible = false;
                foreach (var s in Screen.AllScreens)
                    if (s.WorkingArea.IntersectsWith(r)) { visible = true; break; }
                if (visible && r.Width >= MinimumSize.Width && r.Height >= MinimumSize.Height) Bounds = r;
                if (p.Length > 4 && p[4] == "1") WindowState = FormWindowState.Maximized;
            }
            catch { }
        }

        private void SaveWindow()
        {
            try
            {
                var r = fullScreen ? prevBounds : (WindowState == FormWindowState.Normal ? Bounds : RestoreBounds);
                bool max = fullScreen ? prevState == FormWindowState.Maximized : WindowState == FormWindowState.Maximized;
                Directory.CreateDirectory(dataDir);
                File.WriteAllText(WindowFile, r.X + "," + r.Y + "," + r.Width + "," + r.Height + "," + (max ? "1" : "0"));
            }
            catch { }
        }

        protected override void WndProc(ref Message m)
        {
            if (Program.WmShowMe != 0 && m.Msg == Program.WmShowMe)
            {
                if (WindowState == FormWindowState.Minimized) WindowState = FormWindowState.Normal;
                Show();
                Activate();
                TopMost = true;
                TopMost = false;
            }
            base.WndProc(ref m);
        }

        /* ------------------------------------------------------------------ outils */

        private static string Fingerprint(byte[] h)
        {
            var b = new StringBuilder();
            for (int i = 0; i < 6; i++)
            {
                if (i > 0) b.Append(':');
                b.Append(h[i].ToString("X2"));
            }
            return b.ToString();
        }

        /// <summary>Chaîne JavaScript sûre (guillemets, retours à la ligne, U+2028/2029 échappés).</summary>
        private static string Js(string s)
        {
            if (s == null) s = "";
            var b = new StringBuilder(s.Length + 16);
            b.Append('"');
            foreach (char c in s)
            {
                switch (c)
                {
                    case '\\': b.Append("\\\\"); break;
                    case '"': b.Append("\\\""); break;
                    case '\n': b.Append("\\n"); break;
                    case '\r': b.Append("\\r"); break;
                    case '\t': b.Append("\\t"); break;
                    default:
                        if (c < 0x20 || c == '\u2028' || c == '\u2029' || c == '<') b.Append("\\u").Append(((int)c).ToString("x4"));
                        else b.Append(c);
                        break;
                }
            }
            b.Append('"');
            return b.ToString();
        }
    }
}
