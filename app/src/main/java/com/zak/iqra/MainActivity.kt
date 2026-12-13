package com.zak.iqra

import android.Manifest
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.AnticipateInterpolator
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.webkit.GeolocationPermissions
import android.webkit.RenderProcessGoneDetail
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.FileInputStream
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

private const val EXPIRED_HTML = """<!doctype html><html lang="fr"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<body style="margin:0;background:#071A14;color:#EDEAE0;font:17px/1.6 sans-serif;display:flex;min-height:100vh;align-items:center;justify-content:center">
<div style="max-width:420px;padding:32px;text-align:center"><div style="font-size:56px">⏳</div>
<h1 style="color:#DCC49A;font-size:22px">Cette version de test a expiré</h1>
<p>Merci d'avoir testé Takbira. Demande la nouvelle version à la personne qui te l'a confiée, ou installe la version officielle.</p></div></body></html>"""

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pageReady = false

    // Contenus téléchargés (texte + audio), servis à la page sous /offline/
    private val offRoot by lazy { File(filesDir, "offline").apply { mkdirs() } }
    private val pool = Executors.newFixedThreadPool(3)
    private val jobs = ConcurrentHashMap<String, AtomicBoolean>()

    // V2 19 : lecture de pages texte pour les Invocations, sur une liste fermée de sites seulement
    private val netPool = Executors.newFixedThreadPool(2)
    private val netHosts = setOf("www.hisnulmuslim.com", "hisnulmuslim.com", "opendua.hdfund.org", "api.opendua.org", "www.mp3quran.net", "mp3quran.net",
        // V2 25 : titres des vidéos ajoutées (oEmbed)
        "www.youtube.com", "vimeo.com", "www.dailymotion.com")

    private var fileCallback: ValueCallback<Array<Uri>>? = null

    // V2 25 : vidéo en plein écran (lecteur vidéo, YouTube) et lien partagé depuis une autre appli
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    @Volatile private var sharedText: String? = null
    private var geoCallback: GeolocationPermissions.Callback? = null
    private var geoOrigin: String? = null

    private val pickFiles = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        val uris: Array<Uri>? = when {
            res.resultCode != RESULT_OK || data == null -> null
            data.clipData != null -> Array(data.clipData!!.itemCount) { i -> data.clipData!!.getItemAt(i).uri }
            data.data != null -> arrayOf(data.data!!)
            else -> null
        }
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    // V2 27 : Bibliothèque PDF / DOC / DOCX (import, conversion et rendu des pages hors du fil principal)
    private val biblioLazy = lazy { Biblio(this) { j -> js("window.__bib && __bib(" + JSONObject.quote(j) + ")") } }
    private val biblio by biblioLazy
    private val pickBiblio = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        biblio.importUris(uris)
    }

    private var askedNotif = false
    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // V2 16 : micro pour la récitation (le son est traité dans la page, sur l'appareil)
    private var micRequest: android.webkit.PermissionRequest? = null
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val req = micRequest; micRequest = null
        try { if (granted) req?.grant(arrayOf(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE)) else req?.deny() } catch (_: Exception) { }
    }

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val granted = res.values.any { it }
        geoCallback?.invoke(geoOrigin, granted, false)
        geoCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)

        // L'écran de démarrage reste affiché tant que la page n'est pas prête (max ~1,5 s)
        val t0 = System.currentTimeMillis()
        splash.setKeepOnScreenCondition { !pageReady && System.currentTimeMillis() - t0 < 1500 }
        // Sortie animée de l'écran de démarrage : l'icône grossit et s'efface
        splash.setOnExitAnimationListener { provider ->
            val icon = provider.iconView
            val sx = ObjectAnimator.ofFloat(icon, View.SCALE_X, 1f, 1.6f)
            val sy = ObjectAnimator.ofFloat(icon, View.SCALE_Y, 1f, 1.6f)
            val fade = ObjectAnimator.ofFloat(provider.view, View.ALPHA, 1f, 0f)
            AnimatorSet().apply {
                playTogether(sx, sy, fade)
                duration = 450
                interpolator = AnticipateInterpolator(1.2f)
                doOnEndCompat { provider.remove() }
                start()
            }
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#071A14"))
        web = WebView(this)
        root.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)

        // Marges pour la barre d'état, la barre de navigation et le clavier (Android 15 bord à bord)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        // V2 15 : pas d'inspection de la page (chrome://inspect) dans les versions publiées
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        // Version bêta arrivée à expiration : on n'ouvre pas l'appli
        if (BuildConfig.EXPIRES > 0L && System.currentTimeMillis() > BuildConfig.EXPIRES) {
            pageReady = true
            web.loadDataWithBaseURL(null, EXPIRED_HTML, "text/html", "utf-8", null)
            return
        }

        tts = TextToSpeech(this, this)

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", Seal.Handler(this))
            .addPathHandler("/offline/", WebViewAssetLoader.InternalStoragePathHandler(this, offRoot))
            .build()

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setGeolocationEnabled(true)
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            textZoom = 100
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        // Le moteur de la page garde une priorité haute même écran éteint / appli en arrière-plan
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        }
        // Commandes venant de la notification, de l'écran verrouillé ou du casque
        PlaybackService.onAction = { a -> web.evaluateJavascript("window.iqraMedia && iqraMedia('$a')", null) }
        web.isVerticalScrollBarEnabled = false
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.setBackgroundColor(Color.parseColor("#071A14"))
        web.addJavascriptInterface(Bridge(), "Android")

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                rangeOffline(request) ?: biblioPage(request) ?: loader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.host == "appassets.androidplatform.net") return false
                if (!request.isForMainFrame) return false
                // Liens externes (Sunnah.com, Mawaqit, clés d'IA…) : ouverts dans le navigateur
                try { startActivity(Intent(Intent.ACTION_VIEW, url)) } catch (_: Exception) { }
                return true
            }

            override fun onPageFinished(view: WebView, url: String) { pageReady = true }

            // Si le moteur de la page plante (manque de mémoire…), on relance proprement au lieu de fermer l'appli
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                runOnUiThread { recreate() }
                return true
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            /** La page demande le micro : accordé uniquement à l'appli elle-même, et seulement pour l'audio. */
            override fun onPermissionRequest(request: android.webkit.PermissionRequest) {
                runOnUiThread {
                    val mine = request.origin?.host == "appassets.androidplatform.net"
                    val audio = request.resources.contains(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                    if (!mine || !audio) { request.deny(); return@runOnUiThread }
                    if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        request.grant(arrayOf(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                    } else {
                        micRequest?.deny(); micRequest = request
                        askMic.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            }

            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                val accept = (params.acceptTypes ?: emptyArray()).flatMap { it.split(",") }.map { it.trim() }.filter { it.contains("/") }
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = if (accept.isNotEmpty() && accept.all { it.startsWith("video/") }) "video/*" else "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
                }
                return try { pickFiles.launch(Intent.createChooser(intent, "Choisir un fichier")); true }
                catch (_: Exception) { fileCallback = null; false }
            }

            override fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
                if (customView != null) { callback.onCustomViewHidden(); return }
                customView = view
                customCallback = callback
                view.setBackgroundColor(Color.BLACK)
                (window.decorView as FrameLayout).addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }

            override fun onHideCustomView() { exitCustomView() }

            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                geoOrigin = origin
                geoCallback = callback
                askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
        }

        // Bouton retour : l'appli remonte d'un niveau (feuille, carnet, chapitre…) avant de se fermer
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customView != null) { exitCustomView(); return }
                web.evaluateJavascript("(window.iqraBack && window.iqraBack()) ? 'ok' : 'no'") { r ->
                    if (r == null || !r.contains("ok")) { if (PlaybackService.running) moveTaskToBack(true) else finish() }
                }
            }
        })

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
        handleShare(intent, false)
    }

    /** V2 25 : « Partager › Takbira » depuis YouTube ou une autre appli : le lien va dans la vidéothèque. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent, true)
    }

    private fun handleShare(i: Intent?, live: Boolean) {
        if (i == null || i.action != Intent.ACTION_SEND) return
        val t = (i.getStringExtra(Intent.EXTRA_TEXT) ?: return).take(2000)
        if (live && pageReady) web.evaluateJavascript("window.iqraShared && iqraShared(" + JSONObject.quote(t) + ")", null)
        else sharedText = t
    }

    private fun exitCustomView() {
        val v = customView ?: return
        customView = null
        try { (window.decorView as FrameLayout).removeView(v) } catch (_: Exception) { }
        try { customCallback?.onCustomViewHidden() } catch (_: Exception) { }
        customCallback = null
        WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = js("window.__ttsEv && window.__ttsEv('start','$id')")
            override fun onDone(id: String) = js("window.__ttsEv && window.__ttsEv('end','$id')")
            @Deprecated("Deprecated in Java")
            override fun onError(id: String) = js("window.__ttsEv && window.__ttsEv('error','$id')")
            override fun onError(id: String, errorCode: Int) = js("window.__ttsEv && window.__ttsEv('error','$id')")
        })
    }

    private fun js(code: String) { web.post { web.evaluateJavascript(code, null) } }

    /** V2 27 : pages PDF de la Bibliothèque, dessinées à la demande (appelé hors du fil principal). */
    private fun biblioPage(req: WebResourceRequest): WebResourceResponse? {
        val u = req.url
        if (u.host != "appassets.androidplatform.net" || u.path?.startsWith("/biblio/") != true) return null
        return biblio.serve(u)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (biblioLazy.isInitialized()) biblio.trim()
    }

    override fun onPause() { super.onPause(); web.evaluateJavascript("window.noteFlush && noteFlush()", null) }

    override fun onDestroy() {
        PlaybackService.onAction = null
        if (!isChangingConfigurations) PlaybackService.stop(this)
        jobs.values.forEach { it.set(true) }
        pool.shutdownNow()
        netPool.shutdownNow()
        if (biblioLazy.isInitialized()) biblio.shutdown()
        tts?.stop(); tts?.shutdown()
        web.destroy()
        super.onDestroy()
    }

    /** Chemin sûr à l'intérieur du dossier hors ligne (refuse « ../ »). */
    private fun safeFile(path: String): File? {
        val f = File(offRoot, path).canonicalFile
        return if (f.path.startsWith(offRoot.canonicalPath + File.separator)) f else null
    }

    /** Télécharge un fichier avec 3 essais ; renvoie sa taille ou -1. */
    private fun fetchTo(url: String, path: String, cancel: AtomicBoolean): Long {
        val dest = safeFile(path) ?: return -1L
        if (dest.exists() && dest.length() > 1024) return dest.length()
        dest.parentFile?.mkdirs()
        val tmp = File(dest.path + ".part")
        for (attempt in 0 until 3) {
            if (cancel.get()) return -1L
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Takbira-Android")
                }
                if (conn.responseCode in 200..299) {
                    var aborted = false
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { output ->
                            val buf = ByteArray(16384)
                            while (true) {
                                if (cancel.get()) { aborted = true; break }
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                            }
                        }
                    }
                    if (aborted) { tmp.delete(); return -1L }
                    if (tmp.length() > 1024 && tmp.renameTo(dest)) return dest.length()
                }
            } catch (_: Exception) {
            } finally {
                conn?.disconnect()
            }
            tmp.delete()
            try { Thread.sleep(800L * (attempt + 1)) } catch (_: InterruptedException) { return -1L }
        }
        return -1L
    }

    /* ------------ V2 19.01 : audio hors ligne lu par plages (Range) ------------ */
    /** Une sourate entière téléchargée (Al-Muhaisni) doit pouvoir se lire à partir de n'importe quel verset :
     *  on répond aux demandes « Range » du lecteur par un morceau du fichier (206). */
    private fun rangeOffline(req: WebResourceRequest): WebResourceResponse? {
        val u = req.url
        if (u.host != "appassets.androidplatform.net") return null
        val p = u.path ?: return null
        if (!p.startsWith("/offline/") || !p.endsWith(".mp3")) return null
        val range = req.requestHeaders?.entries?.firstOrNull { it.key.equals("Range", true) }?.value ?: return null
        val f = safeFile(p.removePrefix("/offline/")) ?: return null
        if (!f.isFile) return null
        val len = f.length()
        val m = Regex("bytes=(\\d*)-(\\d*)").find(range) ?: return null
        val a = m.groupValues[1]
        val b = m.groupValues[2]
        val start: Long
        val end: Long
        if (a.isEmpty()) {
            val n = b.toLongOrNull() ?: return null
            start = maxOf(0L, len - n); end = len - 1
        } else {
            start = a.toLongOrNull() ?: return null
            end = if (b.isEmpty()) len - 1 else minOf(b.toLongOrNull() ?: (len - 1), len - 1)
        }
        if (len == 0L || start >= len || start > end) {
            return WebResourceResponse("audio/mpeg", null, 416, "Range Not Satisfiable",
                mapOf("Content-Range" to "bytes */$len"), ByteArrayInputStream(ByteArray(0)))
        }
        val input = FileInputStream(f)
        input.channel.position(start)
        val count = end - start + 1
        return WebResourceResponse("audio/mpeg", null, 206, "Partial Content",
            mapOf("Content-Range" to "bytes $start-$end/$len", "Accept-Ranges" to "bytes", "Content-Length" to count.toString()),
            Limited(input, count))
    }

    private class Limited(private val inp: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int {
            if (left <= 0) return -1
            val c = inp.read()
            if (c >= 0) left--
            return c
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = inp.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }
        override fun close() = inp.close()
    }

    /* ------------ V2 19 : lecture d'une page texte (Invocations) ------------ */
    private fun netAllowed(u: URL) = (u.protocol == "http" || u.protocol == "https") && u.host.lowercase() in netHosts

    /** Renvoie (code HTTP, texte). Suit au plus 4 redirections, chacune vérifiée dans la liste. -2 = site refusé. */
    private fun netFetch(url: String): Pair<Int, String> {
        var u = URL(url)
        var hops = 0
        while (true) {
            if (!netAllowed(u)) return -2 to ""
            val c = (u.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Takbira-Android")
                setRequestProperty("Accept", "text/html,application/json;q=0.9,*/*;q=0.5")
            }
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: return code to ""
                    if (++hops > 4) return code to ""
                    u = URL(u, loc)
                    continue
                }
                if (code !in 200..299) return code to ""
                val max = 4 * 1024 * 1024
                val bytes = c.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > max) break
                    }
                    out.toByteArray()
                }
                return code to netDecode(bytes, c.contentType)
            } finally {
                c.disconnect()
            }
        }
    }

    private fun charsetOf(name: String?): Charset? = try {
        if (name.isNullOrBlank()) null else Charset.forName(name.trim().trim('"', '\''))
    } catch (_: Exception) { null }

    private fun isUtf8(b: ByteArray): Boolean = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b))
        true
    } catch (_: Exception) { false }

    /** Encodage : en-tête, puis balise meta, puis essai UTF-8 ; « latin » annoncé = windows-1252. */
    private fun netDecode(b: ByteArray, contentType: String?): String {
        var cs = charsetOf(Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(contentType ?: "")?.groupValues?.get(1))
        if (cs == null) {
            val head = String(b, 0, minOf(b.size, 4096), Charsets.ISO_8859_1)
            cs = charsetOf(Regex("charset\\s*=\\s*[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1))
        }
        val utf8 = isUtf8(b)
        if (cs == null) cs = if (utf8) Charsets.UTF_8 else charsetOf("windows-1252") ?: Charsets.ISO_8859_1
        if (cs == Charsets.ISO_8859_1 || cs == Charsets.US_ASCII) cs = charsetOf("windows-1252") ?: cs
        // Annoncé en latin mais réellement écrit en UTF-8 (cas fréquent) : on lit en UTF-8
        if (cs != Charsets.UTF_8 && utf8 && b.any { it < 0 }) cs = Charsets.UTF_8
        return String(b, cs!!)
    }

    /* ------------ Pont JavaScript ⇄ Android ------------ */
    inner class Bridge {
        /** Taille du texte choisie dans les réglages d'accessibilité d'Android. */
        /** État du lecteur : démarre/actualise le service de lecture (notification + arrière-plan). */
        @JavascriptInterface
        fun mediaState(playing: Boolean, title: String, sub: String, posMs: Double, durMs: Double, rate: Double, surahJson: String) {
            runOnUiThread {
                if (playing && !askedNotif && Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    askedNotif = true
                    askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                try {
                    val j = try { JSONObject(surahJson) } catch (_: Exception) { JSONObject() }
                    PlaybackService.update(this@MainActivity, MediaInfo(playing, title, sub, posMs.toLong(), durMs.toLong(),
                        rate.toFloat(), j.optInt("n"), j.optString("ar"), j.optString("lat"), j.optBoolean("pl")))
                } catch (_: Exception) { }
            }
        }

        @JavascriptInterface
        fun mediaStop() { runOnUiThread { PlaybackService.stop(this@MainActivity) } }

        @JavascriptInterface
        fun fontScale(): Float = resources.configuration.fontScale

        @JavascriptInterface
        fun netType(): String {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "none"
            return when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
                else -> "other"
            }
        }

        /** V2 19 : lit une page texte (hisnulmuslim.com, opendua) et répond par window.__netCb(id, ok, code, texte). */
        @JavascriptInterface
        fun netGet(id: String, url: String) {
            val q = JSONObject.quote(id)
            try {
                netPool.execute {
                    val (code, text) = try { netFetch(url) } catch (_: Exception) { -1 to "" }
                    val ok = code in 200..299
                    val body = JSONObject.quote(text).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
                    js("window.__netCb && __netCb($q, $ok, $code, $body)")
                }
            } catch (_: Exception) {
                js("window.__netCb && __netCb($q, false, -1, '')")
            }
        }

        /** Authenticité de cette copie : scellé, signature, testeur et expiration des bêtas. */
        @JavascriptInterface
        fun buildInfo(): String = try {
            JSONObject()
                .put("sealed", Seal.sealed)
                .put("ok", !Seal.sealed || Seal.opened)
                .put("cert", Seal.certShort(this@MainActivity))
                .put("tester", BuildConfig.TESTER)
                .put("expires", BuildConfig.EXPIRES)
                .put("debug", BuildConfig.DEBUG)
                .toString()
        } catch (_: Exception) { "{}" }

        /** Boutique d'installation : « com.android.vending » si installée depuis le Play Store. */
        @Suppress("DEPRECATION")
        @JavascriptInterface
        fun installSource(): String = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                packageManager.getInstallSourceInfo(packageName).installingPackageName ?: ""
            else
                packageManager.getInstallerPackageName(packageName) ?: ""
        } catch (_: Exception) { "" }

        @JavascriptInterface
        fun offWrite(path: String, content: String): Boolean = try {
            val f = safeFile(path)
            if (f == null) false else { f.parentFile?.mkdirs(); f.writeText(content, Charsets.UTF_8); true }
        } catch (_: Exception) { false }

        /** Supprime un fichier, un dossier, ou tous les fichiers dont le nom commence par le préfixe. */
        @JavascriptInterface
        fun offDelete(prefix: String): Boolean {
            val f = safeFile(prefix.trimEnd('/')) ?: return false
            if (f.exists()) return f.deleteRecursively()
            val dir = f.parentFile ?: return false
            dir.listFiles()?.filter { it.name.startsWith(f.name) }?.forEach { it.deleteRecursively() }
            return true
        }

        @JavascriptInterface
        fun offUsage(): String {
            var bytes = 0L; var files = 0
            offRoot.walkTopDown().filter { it.isFile }.forEach { bytes += it.length(); files++ }
            return JSONObject().put("bytes", bytes).put("files", files).put("free", offRoot.usableSpace).toString()
        }

        /** V2 25 : emplacement réel et taille des données de l'appli (Réglages › Données). */
        @JavascriptInterface
        fun dataInfo(): String {
            fun size(f: File): Long = if (!f.exists()) 0L else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val data = File(applicationInfo.dataDir)
            val webDir = File(data, "app_webview")
            return JSONObject()
                .put("app", data.absolutePath)
                .put("files", filesDir.absolutePath)
                .put("off", offRoot.absolutePath)
                .put("web", webDir.absolutePath)
                .put("cache", cacheDir.absolutePath)
                .put("offText", size(File(offRoot, "text")))
                .put("offAudio", size(File(offRoot, "audio")))
                .put("webBytes", size(webDir))
                .put("cacheBytes", size(cacheDir))
                .put("free", filesDir.usableSpace)
                .put("total", filesDir.totalSpace)
                .toString()
        }

        /** V2 25 : texte reçu par « Partager › Takbira » avant que la page soit prête (lu une seule fois). */
        @JavascriptInterface
        fun takeShared(): String { val t = sharedText ?: ""; sharedText = null; return t }

        @JavascriptInterface
        fun offMissing(pathsJson: String): String {
            val arr = JSONArray(pathsJson); val out = JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.getString(i); val f = safeFile(p)
                if (f == null || !f.exists() || f.length() < 512) out.put(p)
            }
            return out.toString()
        }

        /** Télécharge une liste [{url, path}] en arrière-plan (3 en parallèle) et informe la page. */
        @JavascriptInterface
        fun offDownload(job: String, filesJson: String) {
            val arr = JSONArray(filesJson)
            val cancel = AtomicBoolean(false)
            jobs[job] = cancel
            val q = JSONObject.quote(job)
            Thread {
                val total = arr.length()
                val done = AtomicInteger(0); val failed = AtomicInteger(0); val bytes = AtomicLong(0)
                val latch = CountDownLatch(total)
                for (i in 0 until total) {
                    val o = arr.getJSONObject(i)
                    try {
                        pool.execute {
                            try {
                                val n = if (cancel.get()) -1L else fetchTo(o.getString("url"), o.getString("path"), cancel)
                                if (n >= 0) bytes.addAndGet(n) else failed.incrementAndGet()
                            } finally {
                                val d = done.incrementAndGet()
                                js("window.__offEv && __offEv($q,'progress',$d,$total,${bytes.get()},${failed.get()})")
                                latch.countDown()
                            }
                        }
                    } catch (_: Exception) { failed.incrementAndGet(); done.incrementAndGet(); latch.countDown() }
                }
                try { latch.await() } catch (_: InterruptedException) { }
                jobs.remove(job)
                val type = if (cancel.get()) "cancel" else "done"
                js("window.__offEv && __offEv($q,'$type',${done.get()},$total,${bytes.get()},${failed.get()})")
            }.start()
        }

        @JavascriptInterface
        fun offCancel(job: String) { jobs[job]?.set(true) }

        @JavascriptInterface
        fun speak(id: String, text: String, lang: String, rate: Float, pitch: Float) {
            val t = tts ?: return
            if (!ttsReady) { js("window.__ttsEv && window.__ttsEv('error','$id')"); return }
            t.language = Locale.forLanguageTag(lang)
            t.setSpeechRate(rate.coerceIn(0.3f, 2.5f))
            t.setPitch(pitch.coerceIn(0.5f, 2f))
            t.speak(text, TextToSpeech.QUEUE_ADD, Bundle(), id)
        }

        @JavascriptInterface
        fun stopSpeak() { tts?.stop() }

        @JavascriptInterface
        fun hasLang(lang: String): Boolean =
            (tts?.isLanguageAvailable(Locale.forLanguageTag(lang)) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE

        @JavascriptInterface
        fun haptic(kind: String) {
            runOnUiThread {
                web.performHapticFeedback(
                    if (kind == "long") HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP
                )
            }
        }

        @JavascriptInterface
        fun copy(text: String) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Takbira", text))
        }

        // ---- V2 27 : Bibliothèque PDF / DOC / DOCX ----
        @JavascriptInterface
        fun bibPick() {
            runOnUiThread {
                try {
                    pickBiblio.launch(arrayOf("application/pdf", "application/msword",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                } catch (_: Exception) { js("window.__bib && __bib('{\"ev\":\"nopicker\"}')") }
            }
        }

        @JavascriptInterface
        fun bibText(id: String): String = biblio.text(id)

        @JavascriptInterface
        fun bibPresent(idsJson: String): String = biblio.present(idsJson)

        @JavascriptInterface
        fun bibDelete(id: String): Boolean = biblio.delete(id)

        @JavascriptInterface
        fun bibClose() { if (biblioLazy.isInitialized()) biblio.close() }

        @JavascriptInterface
        fun bibUsage(): Double = biblio.usage().toDouble()

        @JavascriptInterface
        fun share(text: String) {
            runOnUiThread {
                val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
                startActivity(Intent.createChooser(i, "Partager"))
            }
        }

        @JavascriptInterface
        fun setBars(color: String, light: Boolean) {
            runOnUiThread {
                try {
                    val c = Color.parseColor(color)
                    root.setBackgroundColor(c)
                    web.setBackgroundColor(c)
                    val ctl = WindowInsetsControllerCompat(window, window.decorView)
                    ctl.isAppearanceLightStatusBars = light
                    ctl.isAppearanceLightNavigationBars = light
                } catch (_: Exception) { }
            }
        }

        /** Enregistre un fichier (export, note .txt, carnet .md) dans « Téléchargements ». */
        @JavascriptInterface
        fun saveFile(name: String, content: String, mime: String): Boolean {
            val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "iqra.txt" }
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safe)
                        put(MediaStore.Downloads.MIME_TYPE, mime.ifBlank { "text/plain" })
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Iqra")
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
                    contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                } else {
                    val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                    File(dir, safe).writeText(content, Charsets.UTF_8)
                    runOnUiThread { Toast.makeText(this@MainActivity, "Enregistré : ${dir.absolutePath}", Toast.LENGTH_LONG).show() }
                }
                true
            } catch (_: Exception) { false }
        }
    }
}

/** Petit utilitaire : action à la fin d'un AnimatorSet sans dépendance supplémentaire. */
private fun AnimatorSet.doOnEndCompat(action: () -> Unit) {
    addListener(object : android.animation.AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: android.animation.Animator) { action() }
    })
}
