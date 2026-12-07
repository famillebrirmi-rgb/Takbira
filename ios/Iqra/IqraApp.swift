import UIKit
import WebKit
import AVFoundation

// MARK: - Démarrage de l'appli

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        // Récitation audible même en mode silencieux, et qui continue écran verrouillé
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio, options: [])
        try? AVAudioSession.sharedInstance().setActive(true)
        return true
    }

    func application(_ application: UIApplication,
                     configurationForConnecting connectingSceneSession: UISceneSession,
                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let cfg = UISceneConfiguration(name: "Default", sessionRole: connectingSceneSession.role)
        cfg.delegateClass = SceneDelegate.self
        return cfg
    }
}

final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options connectionOptions: UIScene.ConnectionOptions) {
        guard let ws = scene as? UIWindowScene else { return }
        let w = UIWindow(windowScene: ws)
        w.rootViewController = WebViewController()
        w.makeKeyAndVisible()
        window = w
    }

    func sceneDidEnterBackground(_ scene: UIScene) {
        (window?.rootViewController as? WebViewController)?.flushNotes()
    }
}

// MARK: - Écran principal : Takbira dans une WKWebView

final class WebViewController: UIViewController, WKScriptMessageHandler, WKNavigationDelegate, WKUIDelegate, UIGestureRecognizerDelegate {

    private var web: WKWebView!
    private var barsLight = false
    private let navy = UIColor(red: 7/255, green: 26/255, blue: 20/255, alpha: 1)

    override var preferredStatusBarStyle: UIStatusBarStyle { barsLight ? .darkContent : .lightContent }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = navy

        // V2 25 : emplacement des données, affiché dans Réglages › Données
        let pathsDict: [String: String] = ["app": appSupport.path, "off": offRoot.path, "home": NSHomeDirectory()]
        let pathsJSON = (try? JSONSerialization.data(withJSONObject: pathsDict)).flatMap { String(data: $0, encoding: .utf8) } ?? "{}"
        let bridge = """
        window.IQRA_IOS = true;
        window.iosBridge = {
          post: function(o){ try{ window.webkit.messageHandlers.iqra.postMessage(o); }catch(e){} },
          haptic: function(k){ this.post({t:'haptic', k:String(k||'tap')}); },
          saveFile: function(n,c,m){ this.post({t:'save', name:String(n||'iqra.txt'), content:String(c||''), mime:String(m||'text/plain')}); return true; },
          setBars: function(c,l){ this.post({t:'bars', color:String(c||'#071a14'), light:!!l}); },
          share: function(t){ this.post({t:'share', text:String(t||'')}); },
          paths: \(pathsJSON)
        };
        """
        let content = WKUserContentController()
        content.add(WeakHandler(self), name: "iqra")
        content.addScriptMessageHandler(OfflineHandler(self), contentWorld: .page, name: "iqraOff")
        content.addUserScript(WKUserScript(source: bridge, injectionTime: .atDocumentStart, forMainFrameOnly: true))

        let cfg = WKWebViewConfiguration()
        cfg.userContentController = content
        cfg.allowsInlineMediaPlayback = true
        cfg.mediaTypesRequiringUserActionForPlayback = []
        // V2 25 : plein écran des vidéos (lecteur de la vidéothèque, YouTube)
        if #available(iOS 15.4, *) { cfg.preferences.isElementFullscreenEnabled = true }
        cfg.websiteDataStore = .default()

        web = WKWebView(frame: .zero, configuration: cfg)
        web.isOpaque = false
        web.backgroundColor = navy
        web.scrollView.backgroundColor = navy
        web.scrollView.contentInsetAdjustmentBehavior = .never
        web.scrollView.bounces = false
        web.navigationDelegate = self
        web.uiDelegate = self
        if #available(iOS 16.4, *) { web.isInspectable = true }

        web.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(web)
        NSLayoutConstraint.activate([
            web.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor),
            web.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            web.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            web.trailingAnchor.constraint(equalTo: view.trailingAnchor)
        ])

        // Glisser depuis le bord gauche = « retour » dans l'appli (carnet › liste, chapitre › recueil…)
        let edge = UIScreenEdgePanGestureRecognizer(target: self, action: #selector(edgeBack(_:)))
        edge.edges = .left
        edge.delegate = self
        view.addGestureRecognizer(edge)

        // L'appli est copiée dans « Application Support » à côté du dossier hors ligne :
        // la page peut ainsi lire directement les fichiers audio téléchargés.
        if let page = installWebApp() {
            web.loadFileURL(page, allowingReadAccessTo: appSupport)
        } else if let url = Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "www") {
            web.loadFileURL(url, allowingReadAccessTo: url.deletingLastPathComponent())
        }

        watchAudioSession()
    }

    // MARK: Pause automatique (V2 23) : appel, Siri, alarme, autre appli, casque débranché

    private var audioObservers: [NSObjectProtocol] = []

    private func watchAudioSession() {
        let nc = NotificationCenter.default
        let session = AVAudioSession.sharedInstance()
        audioObservers.append(nc.addObserver(forName: AVAudioSession.interruptionNotification, object: session, queue: .main) { [weak self] n in
            guard let self = self, let info = n.userInfo,
                  let raw = info[AVAudioSessionInterruptionTypeKey] as? UInt,
                  let type = AVAudioSession.InterruptionType(rawValue: raw) else { return }
            switch type {
            case .began:
                // iOS signale aussi le réveil d'une appli suspendue : ce n'est pas un appel
                if (info[AVAudioSessionInterruptionReasonKey] as? UInt) == 1 { return }
                self.media("fpause")
            case .ended:
                let opts = AVAudioSession.InterruptionOptions(rawValue: (info[AVAudioSessionInterruptionOptionKey] as? UInt) ?? 0)
                if opts.contains(.shouldResume) {
                    try? AVAudioSession.sharedInstance().setActive(true)
                    self.media("fresume")
                }
            @unknown default:
                break
            }
        })
        audioObservers.append(nc.addObserver(forName: AVAudioSession.routeChangeNotification, object: session, queue: .main) { [weak self] n in
            guard let raw = n.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
                  AVAudioSession.RouteChangeReason(rawValue: raw) == .oldDeviceUnavailable else { return }
            self?.media("noisy")
        })
    }

    /// Transmet une action au lecteur de la page (« fpause », « fresume », « noisy »…).
    private func media(_ action: String) {
        web?.evaluateJavaScript("window.iqraMedia && iqraMedia('\(action)')", completionHandler: nil)
    }

    // MARK: Fichiers de l'appli et contenus hors ligne

    let appSupport: URL = {
        let u = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Takbira", isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        var v = u; var rv = URLResourceValues(); rv.isExcludedFromBackup = true; try? v.setResourceValues(rv)
        return u
    }()
    lazy var offRoot: URL = {
        let u = appSupport.appendingPathComponent("offline", isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        return u
    }()
    private var jobs: [String: CancelFlag] = [:]
    private let jobsLock = NSLock()

    private func installWebApp() -> URL? {
        guard let src = Bundle.main.url(forResource: "www", withExtension: nil) else { return nil }
        let dst = appSupport.appendingPathComponent("www", isDirectory: true)
        let fm = FileManager.default
        try? fm.removeItem(at: dst)
        do { try fm.copyItem(at: src, to: dst) } catch { return nil }
        _ = offRoot
        return dst.appendingPathComponent("index.html")
    }

    /// Chemin sûr dans le dossier hors ligne (refuse « ../ »).
    private func safeFile(_ path: String) -> URL? {
        let f = offRoot.appendingPathComponent(path).standardizedFileURL
        return f.path.hasPrefix(offRoot.standardizedFileURL.path + "/") ? f : nil
    }

    func offOp(_ op: String, _ d: [String: Any], _ reply: @escaping (Any?, String?) -> Void) {
        let fm = FileManager.default
        switch op {
        case "write":
            guard let f = safeFile(d["path"] as? String ?? "") else { reply(false, nil); return }
            try? fm.createDirectory(at: f.deletingLastPathComponent(), withIntermediateDirectories: true)
            reply((try? (d["content"] as? String ?? "").write(to: f, atomically: true, encoding: .utf8)) != nil, nil)
        case "read":
            guard let f = safeFile(d["path"] as? String ?? ""), let t = try? String(contentsOf: f, encoding: .utf8) else { reply(NSNull(), nil); return }
            reply(t, nil)
        case "delete":
            let p = (d["path"] as? String ?? "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            guard let f = safeFile(p) else { reply(false, nil); return }
            if fm.fileExists(atPath: f.path) { try? fm.removeItem(at: f) }
            else if let items = try? fm.contentsOfDirectory(at: f.deletingLastPathComponent(), includingPropertiesForKeys: nil) {
                for i in items where i.lastPathComponent.hasPrefix(f.lastPathComponent) { try? fm.removeItem(at: i) }
            }
            reply(true, nil)
        case "missing":
            let paths = d["paths"] as? [String] ?? []
            let miss = paths.filter { p in
                guard let f = safeFile(p), let a = try? fm.attributesOfItem(atPath: f.path), let n = a[.size] as? NSNumber else { return true }
                return n.intValue < 512
            }
            reply(miss, nil)
        case "usage":
            var bytes: Int64 = 0, files = 0
            if let en = fm.enumerator(at: offRoot, includingPropertiesForKeys: [.fileSizeKey]) {
                for case let u as URL in en {
                    if let s = try? u.resourceValues(forKeys: [.fileSizeKey]).fileSize { bytes += Int64(s); files += 1 }
                }
            }
            let free = (try? URL(fileURLWithPath: NSHomeDirectory()).resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]).volumeAvailableCapacityForImportantUsage) ?? 0
            reply(["bytes": bytes, "files": files, "free": free], nil)
        case "download":
            let job = d["job"] as? String ?? "j"
            let files = (d["files"] as? [[String: Any]] ?? []).map { ($0["url"] as? String ?? "", $0["path"] as? String ?? "") }
            download(job: job, files: files)
            reply(true, nil)
        case "cancel":
            jobsLock.lock(); jobs[d["job"] as? String ?? ""]?.value = true; jobsLock.unlock()
            reply(true, nil)
        default:
            reply(nil, "opération inconnue")
        }
    }

    private func download(job: String, files: [(String, String)]) {
        let cancel = CancelFlag()
        jobsLock.lock(); jobs[job] = cancel; jobsLock.unlock()
        DispatchQueue.global(qos: .utility).async {
            let total = files.count
            var done = 0, failed = 0
            var bytes: Int64 = 0
            let lock = NSLock(), group = DispatchGroup(), slots = DispatchSemaphore(value: 3)
            for (url, path) in files {
                slots.wait(); group.enter()
                DispatchQueue.global(qos: .utility).async {
                    let n = cancel.value ? -1 : self.fetchTo(url, path, cancel)
                    lock.lock()
                    done += 1
                    if n >= 0 { bytes += n } else { failed += 1 }
                    let d = done, b = bytes, fl = failed
                    lock.unlock()
                    self.js("window.__offEv && __offEv('\(job)','progress',\(d),\(total),\(b),\(fl))")
                    slots.signal(); group.leave()
                }
            }
            group.wait()
            self.jobsLock.lock(); self.jobs[job] = nil; self.jobsLock.unlock()
            let type = cancel.value ? "cancel" : "done"
            self.js("window.__offEv && __offEv('\(job)','\(type)',\(done),\(total),\(bytes),\(failed))")
        }
    }

    /// Télécharge un fichier (3 essais) ; renvoie sa taille ou -1.
    private func fetchTo(_ urlString: String, _ path: String, _ cancel: CancelFlag) -> Int64 {
        guard let dest = safeFile(path), let url = URL(string: urlString) else { return -1 }
        let fm = FileManager.default
        if let a = try? fm.attributesOfItem(atPath: dest.path), let s = a[.size] as? NSNumber, s.int64Value > 1024 { return s.int64Value }
        try? fm.createDirectory(at: dest.deletingLastPathComponent(), withIntermediateDirectories: true)
        for attempt in 0..<3 {
            if cancel.value { return -1 }
            var req = URLRequest(url: url, timeoutInterval: 30)
            req.setValue("Takbira-iOS", forHTTPHeaderField: "User-Agent")
            var result: Data? = nil
            let sem = DispatchSemaphore(value: 0)
            URLSession.shared.dataTask(with: req) { data, resp, _ in
                if let h = resp as? HTTPURLResponse, (200..<300).contains(h.statusCode) { result = data }
                sem.signal()
            }.resume()
            sem.wait()
            if let data = result, data.count > 1024, (try? data.write(to: dest, options: .atomic)) != nil { return Int64(data.count) }
            Thread.sleep(forTimeInterval: 0.8 * Double(attempt + 1))
        }
        return -1
    }

    private func js(_ code: String) {
        DispatchQueue.main.async { [weak self] in self?.web?.evaluateJavaScript(code, completionHandler: nil) }
    }

    func flushNotes() { web?.evaluateJavaScript("window.noteFlush && noteFlush()", completionHandler: nil) }

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

    @objc private func edgeBack(_ g: UIScreenEdgePanGestureRecognizer) {
        guard g.state == .ended, g.translation(in: view).x > 70 else { return }
        web.evaluateJavaScript("(window.iqraBack && window.iqraBack()) ? 1 : 0") { result, _ in
            if (result as? Int) == 1 { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
        }
    }

    // MARK: Messages envoyés par la page

    func userContentController(_ uc: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let d = message.body as? [String: Any], let t = d["t"] as? String else { return }
        switch t {
        case "haptic":
            if (d["k"] as? String) == "long" {
                UINotificationFeedbackGenerator().notificationOccurred(.success)
            } else {
                UIImpactFeedbackGenerator(style: .light).impactOccurred()
            }
        case "save":
            var name = (d["name"] as? String) ?? "iqra.txt"
            name = name.components(separatedBy: CharacterSet(charactersIn: "/\\:*?\"<>|")).joined(separator: "_")
            let url = FileManager.default.temporaryDirectory.appendingPathComponent(name.isEmpty ? "iqra.txt" : name)
            do {
                try ((d["content"] as? String) ?? "").write(to: url, atomically: true, encoding: .utf8)
                share([url])
            } catch { }
        case "share":
            share([(d["text"] as? String) ?? ""])
        case "bars":
            let c = UIColor(hex: (d["color"] as? String) ?? "#071a14") ?? navy
            barsLight = (d["light"] as? Bool) ?? false
            view.backgroundColor = c
            web.backgroundColor = c
            web.scrollView.backgroundColor = c
            setNeedsStatusBarAppearanceUpdate()
        default:
            break
        }
    }

    private func share(_ items: [Any]) {
        let vc = UIActivityViewController(activityItems: items, applicationActivities: nil)
        vc.popoverPresentationController?.sourceView = view
        vc.popoverPresentationController?.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 1, height: 1)
        present(vc, animated: true)
    }

    // MARK: Liens externes → Safari ; tout le reste reste dans l'appli

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        if let url = action.request.url, let scheme = url.scheme?.lowercased() {
            let mainFrame = action.targetFrame?.isMainFrame ?? true
            if mainFrame && (scheme == "http" || scheme == "https" || scheme == "mailto" || scheme == "tel") {
                UIApplication.shared.open(url)
                decisionHandler(.cancel)
                return
            }
        }
        decisionHandler(.allow)
    }

    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                 for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        if let url = action.request.url { UIApplication.shared.open(url) }
        return nil
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { webView.reload() }

    // MARK: Micro de la Récitation : accordé à la page de l'appli (iOS demande l'autorisation une fois)

    func webView(_ webView: WKWebView, requestMediaCapturePermissionFor origin: WKSecurityOrigin,
                 initiatedByFrame frame: WKFrameInfo, type: WKMediaCaptureType,
                 decisionHandler: @escaping (WKPermissionDecision) -> Void) {
        decisionHandler(frame.isMainFrame && type == .microphone ? .grant : .deny)
    }

    // MARK: alert / confirm / prompt (utilisés par l'appli)

    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping () -> Void) {
        let a = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        a.addAction(UIAlertAction(title: "OK", style: .default) { _ in completionHandler() })
        present(a, animated: true)
    }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        let a = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        a.addAction(UIAlertAction(title: "Annuler", style: .cancel) { _ in completionHandler(false) })
        a.addAction(UIAlertAction(title: "OK", style: .default) { _ in completionHandler(true) })
        present(a, animated: true)
    }

    func webView(_ webView: WKWebView, runJavaScriptTextInputPanelWithPrompt prompt: String, defaultText: String?,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (String?) -> Void) {
        let a = UIAlertController(title: nil, message: prompt, preferredStyle: .alert)
        a.addTextField { $0.text = defaultText }
        a.addAction(UIAlertAction(title: "Annuler", style: .cancel) { _ in completionHandler(nil) })
        a.addAction(UIAlertAction(title: "OK", style: .default) { _ in completionHandler(a.textFields?.first?.text) })
        present(a, animated: true)
    }
}

final class CancelFlag { private let l = NSLock(); private var v = false
    var value: Bool { get { l.lock(); defer { l.unlock() }; return v } set { l.lock(); v = newValue; l.unlock() } } }

/// Messages « iqraOff » avec réponse (stockage hors ligne natif)
private final class OfflineHandler: NSObject, WKScriptMessageHandlerWithReply {
    weak var target: WebViewController?
    init(_ t: WebViewController) { target = t }
    func userContentController(_ uc: WKUserContentController, didReceive message: WKScriptMessage,
                               replyHandler: @escaping (Any?, String?) -> Void) {
        guard let d = message.body as? [String: Any], let op = d["op"] as? String, let t = target else { replyHandler(nil, "message invalide"); return }
        t.offOp(op, d, replyHandler)
    }
}

// Évite que WKUserContentController garde l'écran en mémoire indéfiniment
private final class WeakHandler: NSObject, WKScriptMessageHandler {
    weak var target: WKScriptMessageHandler?
    init(_ t: WKScriptMessageHandler) { target = t }
    func userContentController(_ uc: WKUserContentController, didReceive message: WKScriptMessage) {
        target?.userContentController(uc, didReceive: message)
    }
}

private extension UIColor {
    convenience init?(hex: String) {
        var s = hex.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.hasPrefix("#") { s.removeFirst() }
        guard s.count == 6, let v = UInt32(s, radix: 16) else { return nil }
        self.init(red: CGFloat((v >> 16) & 0xFF) / 255, green: CGFloat((v >> 8) & 0xFF) / 255,
                  blue: CGFloat(v & 0xFF) / 255, alpha: 1)
    }
}
