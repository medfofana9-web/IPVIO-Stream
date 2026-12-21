import UIKit
import AVFoundation
import AVKit
import WebKit
import Capacitor
import MobileVLCKit
import Security

// Fof TV for iPhone: the shared Fof TV screens (desktop/renderer) in a Capacitor web view, with native video
// (inline, full screen, AirPlay, picture in picture) and a small native plugin for the sideload expiry reminder.

@UIApplicationMain
class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        // Sound even with the silent switch on, and keep playing over AirPlay / picture in picture
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback, options: [])
        try? AVAudioSession.sharedInstance().setActive(true)
        return true
    }

    func application(_ app: UIApplication, open url: URL, options: [UIApplication.OpenURLOptionsKey: Any] = [:]) -> Bool {
        return ApplicationDelegateProxy.shared.application(app, open: url, options: options)
    }
}

// Main screen: Capacitor's view controller with video playback allowed inline, without a tap, and over AirPlay
class FofViewController: CAPBridgeViewController {
    override open func webViewConfiguration(for instanceConfiguration: InstanceConfiguration) -> WKWebViewConfiguration {
        let c = super.webViewConfiguration(for: instanceConfiguration)
        c.allowsInlineMediaPlayback = true
        c.mediaTypesRequiringUserActionForPlayback = []
        c.allowsAirPlayForMediaPlayback = true
        c.allowsPictureInPictureMediaPlayback = true
        return c
    }

    override open func capacitorDidLoad() {
        bridge?.registerPluginInstance(FofNativePlugin())
    }

    override var preferredStatusBarStyle: UIStatusBarStyle { .lightContent }
}

// window.Capacitor.Plugins.FofNative
@objc(FofNativePlugin)
public class FofNativePlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "FofNativePlugin"
    public let jsName = "FofNative"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "info", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "openSideStore", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "playNative", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "playVlc", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "setVlcCaptions", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "sessionVault", returnType: CAPPluginReturnPromise)
    ]

    @objc func sessionVault(_ call: CAPPluginCall) {
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "com.fof.tv.ios.session", kSecAttrAccount as String: "account"]
        switch call.getString("op") ?? "" {
        case "read":
            var q = query; q[kSecReturnData as String] = true; q[kSecMatchLimit as String] = kSecMatchLimitOne
            var result: CFTypeRef?; let status = SecItemCopyMatching(q as CFDictionary, &result)
            if status == errSecItemNotFound { call.resolve(["ok": true]); return }
            guard status == errSecSuccess, let data = result as? Data, let value = String(data: data, encoding: .utf8) else { call.resolve(["ok": false]); return }
            call.resolve(["ok": true, "value": value])
        case "write":
            guard let value = call.getString("value"), let data = value.data(using: .utf8), data.count <= 65536 else { call.resolve(["ok": false]); return }
            let attrs: [String: Any] = [kSecValueData as String: data, kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
            var status = SecItemUpdate(query as CFDictionary, attrs as CFDictionary)
            if status == errSecItemNotFound { var q = query; attrs.forEach { q[$0.key] = $0.value }; status = SecItemAdd(q as CFDictionary, nil) }
            call.resolve(["ok": status == errSecSuccess])
        case "clear":
            let status = SecItemDelete(query as CFDictionary); call.resolve(["ok": status == errSecSuccess || status == errSecItemNotFound])
        default: call.resolve(["ok": false])
        }
    }

    private weak var activeVlc: VlcPlayerViewController?
    private var activeCaptionId = ""

    @objc func setVlcCaptions(_ call: CAPPluginCall) {
        guard let id = call.getString("captionId"), let text = call.getString("cuesJson"), text.utf8.count <= 2_500_000,
              let data = text.data(using: .utf8), let cues = try? JSONDecoder().decode([VlcCaption].self, from: data) else { call.resolve(); return }
        DispatchQueue.main.async {
            if self.activeCaptionId == id { self.activeVlc?.setCaptions(Array(cues.prefix(12000))) }
            call.resolve()
        }
    }

    // App version and the date the signing profile runs out (free Apple IDs: 7 days after the last refresh)
    @objc func info(_ call: CAPPluginCall) {
        var out: [String: Any] = [
            "version": Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "",
            "build": Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? ""
        ]
        if let d = FofNativePlugin.profileExpiry() { out["expires"] = ISO8601DateFormatter().string(from: d) }
        call.resolve(out)
    }

    @objc func openSideStore(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            for s in ["sidestore://", "altstore://"] {
                if let u = URL(string: s), UIApplication.shared.canOpenURL(u) { UIApplication.shared.open(u); break }
            }
            call.resolve()
        }
    }

    // Apple's own player: keeps playing over AirPlay and in picture in picture when Fof TV is closed or the phone is locked
    @objc func playNative(_ call: CAPPluginCall) {
        guard let s = call.getString("url"), let url = URL(string: s) else { call.reject("bad url"); return }
        let start = call.getDouble("start") ?? 0
        let wantAirPlay = call.getBool("airplay") ?? false
        let audioLanguage = call.getString("preferredAudioLanguage") ?? ""
        DispatchQueue.main.async {
            let player = AVPlayer(url: url)
            if !audioLanguage.isEmpty {
                player.setMediaSelectionCriteria(AVPlayerMediaSelectionCriteria(preferredLanguages: [audioLanguage], preferredMediaCharacteristics: []), forMediaCharacteristic: .audible)
            }
            player.allowsExternalPlayback = true
            player.usesExternalPlaybackWhileExternalScreenIsActive = true
            let vc = AVPlayerViewController()
            vc.player = player
            vc.allowsPictureInPicturePlayback = true
            vc.canStartPictureInPictureAutomaticallyFromInline = true
            vc.updatesNowPlayingInfoCenter = true
            vc.modalPresentationStyle = .fullScreen
            self.bridge?.viewController?.present(vc, animated: true) {
                if start > 1 { player.seek(to: CMTime(seconds: start, preferredTimescale: 600)) }
                player.play()
                // Open the AirPlay list right away (same as tapping AirPlay in Apple's player)
                if wantAirPlay {
                    let picker = AVRoutePickerView(frame: CGRect(x: 0, y: 0, width: 1, height: 1))
                    vc.view.addSubview(picker)
                    for case let b as UIButton in picker.subviews { b.sendActions(for: .touchUpInside) }
                }
            }
            call.resolve()
        }
    }

    // VLC player for .mkv / .avi (Apple's player cannot open them). Resolves when closed: position and duration in
    // seconds, ended (played to the end), failed (did not start)
    @objc func playVlc(_ call: CAPPluginCall) {
        guard let s = call.getString("url"), let url = URL(string: s) else { call.reject("bad url"); return }
        call.keepAlive = false
        DispatchQueue.main.async {
            var vcRef: VlcPlayerViewController?
            let vc = VlcPlayerViewController(url: url, title: call.getString("title") ?? "", subtitle: call.getString("sub") ?? "", start: call.getDouble("start") ?? 0) { pos, dur, ended, failed in
                call.resolve(["position": pos, "duration": dur, "ended": ended, "failed": failed, "tv": vcRef?.toTv ?? false, "captions": vcRef?.captionsEnabled ?? true, "captionOffset": vcRef?.captionOffset ?? 0, "audioLanguage": vcRef?.chosenAudioLanguage ?? ""])
                vcRef = nil
            }
            vcRef = vc
            self.activeVlc = vc
            self.activeCaptionId = call.getString("captionId") ?? ""
            vc.captionsEnabled = call.getBool("captions") ?? true
            vc.preferredAudioLanguage = call.getString("preferredAudioLanguage") ?? "en"
            vc.captionOffset = min(60000, max(-60000, call.getDouble("captionOffset") ?? 0))
            vc.introImdb = call.getString("introImdb") ?? ""
            vc.introSeason = call.getInt("introSeason") ?? 0
            vc.introEpisode = call.getInt("introEpisode") ?? 0
            vc.modalPresentationStyle = .fullScreen
            self.bridge?.viewController?.present(vc, animated: true)
        }
    }

    static func profileExpiry() -> Date? {
        guard let path = Bundle.main.path(forResource: "embedded", ofType: "mobileprovision"),
              let data = FileManager.default.contents(atPath: path),
              let text = String(data: data, encoding: .isoLatin1),
              let start = text.range(of: "<?xml"), let end = text.range(of: "</plist>") else { return nil }
        let xml = String(text[start.lowerBound..<end.upperBound])
        guard let plist = try? PropertyListSerialization.propertyList(from: Data(xml.utf8), options: [], format: nil) as? [String: Any] else { return nil }
        return plist["ExpirationDate"] as? Date
    }
}

// Full-screen VLC player with the Fof TV look: tap to show/hide the controls; back and forward 10 s, play/pause,
// a seek bar, time, close. The picture keeps the screen on while it plays.
struct VlcCaption: Decodable {
    let start: Double, end: Double, text: String
}

final class VlcPlayerViewController: UIViewController, VLCMediaPlayerDelegate {
    var captionsEnabled = true
    private var captions: [VlcCaption] = []
    private let captionLabel = UILabel()
    private var embeddedEnglish: Int32?
    private var captionButton: UIButton?
    var captionOffset: Double = 0
    var introImdb = "", introSeason = 0, introEpisode = 0
    private var introAsked = false
    private var introTask: URLSessionDataTask?
    private var introWindows: [(kind: String, start: Double, end: Double)] = []
    private var introUndo: (position: Int32, until: TimeInterval)?
    private let introButton = UIButton(type: .system)
    private func refreshIntro(_ time: Int32, _ length: Int32) {
        if !introAsked && length > 0 && introSeason > 0 && introEpisode > 0 && introImdb.range(of: "^tt[0-9]+$", options: .regularExpression) != nil {
            introAsked = true
            var u = URLComponents(string: "https://api.skipdb.tv/api/segments")!
            u.queryItems = [URLQueryItem(name: "imdb_id", value: introImdb), URLQueryItem(name: "season", value: String(introSeason)), URLQueryItem(name: "episode", value: String(introEpisode)), URLQueryItem(name: "duration", value: String(Int((Double(length)/1000).rounded())))]
            if let url = u.url {
                var req = URLRequest(url: url); req.timeoutInterval = 8
                introTask = URLSession.shared.dataTask(with: req) { [weak self] data, response, _ in
                    guard let data = data, (response as? HTTPURLResponse)?.statusCode == 200, let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return }
                    let g = obj["segments"] as? [String: Any] ?? obj
                    var result: [(kind: String, start: Double, end: Double)] = []
                    for k in ["recap", "intro"] {
                        guard let seg = g[k] as? [String: Any], let a = seg["start_ms"] as? Double, let b = seg["end_ms"] as? Double else { continue }
                        let conf = seg["confidence"] as? Double ?? 1
                        guard a.isFinite, b.isFinite, conf.isFinite, conf >= 0.7, conf <= 1, a >= 0, b <= Double(length), b-a >= 5000, b-a <= (k == "recap" ? 240000 : 180000), a <= Double(length) * (k == "recap" ? 0.35 : 0.5) else { continue }
                        result.append((k,a,b))
                    }
                    let windows = result
                    DispatchQueue.main.async { guard let self = self, !self.finished else { return }; self.introWindows = windows }
                }; introTask?.resume()
            }
        }
        let w = introWindows.first { Double(time) >= $0.start && Double(time) < $0.end-1000 && $0.end <= Double(length) }
        let undo = introUndo.map { $0.until > ProcessInfo.processInfo.systemUptime } ?? false
        let fallback = introSeason > 0 && introEpisode > 0 && length > 0 && introWindows.isEmpty && controls.alpha > 0.5 && Double(time) < min(720000, Double(length)/2)
        introButton.isHidden = w == nil && !undo && !fallback
        introButton.setTitle(w.map { $0.kind == "recap" ? "Skip Recap" : "Skip Intro" } ?? (undo ? "Undo skip" : "Skip forward 30 s"), for: .normal)
    }
    @objc private func skipIntroTapped() {
        let t = player.time.intValue, len = player.media?.length.intValue ?? 0
        if let w = introWindows.first(where: { Double(t) >= $0.start && Double(t) < $0.end-1000 && $0.end <= Double(len) }) {
            introUndo = (t, ProcessInfo.processInfo.systemUptime + 12); player.time = VLCTime(int: Int32(w.end)); lastAdvance = ProcessInfo.processInfo.systemUptime
        } else if let undo = introUndo, undo.until > ProcessInfo.processInfo.systemUptime {
            introUndo = nil; player.time = VLCTime(int: undo.position); lastAdvance = ProcessInfo.processInfo.systemUptime
        } else if introSeason > 0 && introEpisode > 0 && len > 0 && introWindows.isEmpty && Double(t) < min(720000, Double(len)/2) {
            introUndo = (t, ProcessInfo.processInfo.systemUptime + 12); player.time = VLCTime(int: Int32(min(Int64(t)+30000, Int64(len)-1000))); lastAdvance = ProcessInfo.processInfo.systemUptime
        }
    }
    func setCaptions(_ cues: [VlcCaption]) {
        captions = cues.filter { $0.start.isFinite && $0.end.isFinite && $0.end > $0.start }.sorted { $0.start < $1.start }
        refreshCaptions()
    }
    private func refreshCaptions() {
        let names = player.videoSubTitlesNames as? [String] ?? []
        let ids = player.videoSubTitlesIndexes as? [NSNumber] ?? []
        if let i = names.firstIndex(where: { $0.localizedCaseInsensitiveContains("english") }), i < ids.count { embeddedEnglish = ids[i].int32Value }
        if captionsEnabled, let track = embeddedEnglish {
            if player.currentVideoSubTitleIndex != track { player.currentVideoSubTitleIndex = track }
            captionLabel.text = nil
        } else {
            if (!captionsEnabled || !captions.isEmpty) && player.currentVideoSubTitleIndex != -1 { player.currentVideoSubTitleIndex = -1 }
            let t = Double(player.time.intValue) - captionOffset
            var low = 0, high = captions.count
            while low < high { let mid = (low + high) / 2; if captions[mid].start <= t { low = mid + 1 } else { high = mid } }
            let lines = captions[max(0, low - 32)..<low].filter { $0.end > t }.map { $0.text }.joined(separator: "\n")
            captionLabel.text = captionsEnabled ? lines : nil
        }
        captionButton?.tintColor = captionsEnabled ? .white : .gray
    }
    @objc private func toggleCaptions() { captionsEnabled.toggle(); refreshCaptions(); scheduleHide() }
    @objc private func captionTiming(_ gesture: UILongPressGestureRecognizer) {
        guard gesture.state == .began, embeddedEnglish == nil, !captions.isEmpty else { return }
        let alert = UIAlertController(title: "Subtitle timing", message: String(format: "%+.1f seconds", captionOffset / 1000), preferredStyle: .alert)
        for (title,delta) in [("Earlier 0.5 s", -500.0), ("Later 0.5 s", 500.0), ("Reset", 0.0)] {
            alert.addAction(UIAlertAction(title: title, style: .default) { [weak self] _ in
                guard let self = self else { return }; self.captionOffset = delta == 0 ? 0 : min(60000, max(-60000, self.captionOffset + delta)); self.refreshCaptions()
            })
        }
        alert.addAction(UIAlertAction(title: "Done", style: .cancel)); present(alert, animated: true)
    }
    // Track names come from VLC's actual media selection, never from captions or provider names.
    var preferredAudioLanguage = "en"
    var chosenAudioLanguage = ""
    private var audioChoiceMade = false
    private var lastAudioCatalog = ""
    private weak var audioButton: UIButton?
    private func languageOfAudio(_ name: String) -> String {
        let lower = name.lowercased().replacingOccurrences(of: "^track\\s+\\d+\\s*[-:]\\s*\\[?", with: "", options: .regularExpression)
        let names: [(String, String)] = [("english|eng|en", "en"), ("italian|italiano|ita|it", "it"),
            ("spanish|español|spa|es", "es"), ("french|français|fra|fre|fr", "fr"),
            ("german|deutsch|deu|ger|de", "de"), ("portuguese|por|pt", "pt"),
            ("arabic|ara|ar", "ar"), ("japanese|jpn|ja", "ja"), ("korean|kor|ko", "ko"),
            ("chinese|zho|zh", "zh"), ("hindi|hin|hi", "hi"), ("russian|rus|ru", "ru")]
        for (pattern, code) in names {
            if lower.range(of: "^(?:"+pattern+")($|[\\s(\\[·-])", options: .regularExpression) != nil { return code }
        }
        return ""
    }
    private func descriptiveAudio(_ name: String) -> Bool {
        return name.range(of: "audio[ -]description|descriptive[ -]audio|commentary|\\bAD\\b", options: [.regularExpression, .caseInsensitive]) != nil
    }
    private func audioChoices() -> [(String, Int32)] {
        let names = player.audioTrackNames as? [String] ?? []
        let ids = player.audioTrackIndexes as? [NSNumber] ?? []
        return zip(names, ids).map { ($0.0, $0.1.int32Value) }.filter { $0.1 >= 0 }
    }
    private func refreshAudio() {
        guard !audioChoiceMade, !preferredAudioLanguage.isEmpty else { return }
        let choices = audioChoices()
        let fingerprint = choices.map { "\($0.1):\($0.0)" }.joined(separator: "|")
        guard fingerprint != lastAudioCatalog else { return }
        lastAudioCatalog = fingerprint
        if let match = choices.first(where: {
            languageOfAudio($0.0) == preferredAudioLanguage && !descriptiveAudio($0.0)
        }) {
            audioChoiceMade = true
            if player.currentAudioTrackIndex != match.1 { player.currentAudioTrackIndex = match.1 }
        }
    }
    @objc private func audioTapped() {
        hideTimer?.invalidate()
        let choices = audioChoices()
        let alert = UIAlertController(title: "Audio", message: choices.isEmpty ? "Audio languages are not exposed by this stream." : "Available tracks", preferredStyle: .actionSheet)
        for (name, id) in choices {
            alert.addAction(UIAlertAction(title: (id == player.currentAudioTrackIndex ? "✓ " : "") + name, style: .default) { [weak self] _ in
                guard let self = self else { return }
                self.audioChoiceMade = true
                self.player.currentAudioTrackIndex = id
                self.chosenAudioLanguage = self.descriptiveAudio(name) ? "" : self.languageOfAudio(name)
                self.scheduleHide()
            })
        }
        alert.addAction(UIAlertAction(title: "Done", style: .cancel) { [weak self] _ in self?.scheduleHide() })
        if let popover = alert.popoverPresentationController, let button = audioButton {
            popover.sourceView = button; popover.sourceRect = button.bounds
        }
        present(alert, animated: true)
    }
    private let url: URL, titleText: String, subtitleText: String, start: Double
    private let done: (Double, Double, Bool, Bool) -> Void
    var toTv = false
    private let player = VLCMediaPlayer()
    private let video = UIView(), controls = UIView(), slider = UISlider(), timeLabel = UILabel(), remainingLabel = UILabel(), playButton = UIButton(type: .system)
    private let cinemaShade = CAGradientLayer()
    private var captionBottom: NSLayoutConstraint?
    private let spinner = UIActivityIndicatorView(style: .large)
    private var finished = false, started = false, sliding = false, ended = false
    private var hideTimer: Timer?, tick: Timer?, startWatch: Timer?
    private var lastPosition: Int32 = -1
    private var lastAdvance = ProcessInfo.processInfo.systemUptime
    private var userPaused = false

    init(url: URL, title: String, subtitle: String, start: Double, done: @escaping (Double, Double, Bool, Bool) -> Void) {
        self.url = url; self.titleText = title; self.subtitleText = subtitle; self.start = start; self.done = done
        super.init(nibName: nil, bundle: nil)
    }
    required init?(coder: NSCoder) { fatalError() }

    override var prefersStatusBarHidden: Bool { true }
    override var prefersHomeIndicatorAutoHidden: Bool { true }
    override var supportedInterfaceOrientations: UIInterfaceOrientationMask { .allButUpsideDown }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        video.frame = view.bounds; video.autoresizingMask = [.flexibleWidth, .flexibleHeight]; video.backgroundColor = .black
        video.isUserInteractionEnabled = false   // VLC's picture view took every tap, so the controls never came back
        view.addSubview(video)
        spinner.color = .white; spinner.translatesAutoresizingMaskIntoConstraints = false; spinner.startAnimating()
        view.addSubview(spinner)
        NSLayoutConstraint.activate([spinner.centerXAnchor.constraint(equalTo: view.centerXAnchor), spinner.centerYAnchor.constraint(equalTo: view.centerYAnchor)])
        captionLabel.textColor = .white; captionLabel.font = .systemFont(ofSize: 24, weight: .semibold)
        captionLabel.textAlignment = .center; captionLabel.numberOfLines = 0
        captionLabel.shadowColor = .black; captionLabel.shadowOffset = CGSize(width: 1, height: 2)
        captionLabel.translatesAutoresizingMaskIntoConstraints = false; view.addSubview(captionLabel)
        let captionConstraint = captionLabel.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor, constant: -176)
        captionBottom = captionConstraint
        NSLayoutConstraint.activate([captionLabel.leadingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.leadingAnchor, constant: 24), captionLabel.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -24), captionConstraint])
        buildControls()
        view.bringSubviewToFront(captionLabel)
        introButton.setTitle("Skip Intro", for: .normal); introButton.setTitleColor(.white, for: .normal); introButton.titleLabel?.font = .systemFont(ofSize: 16, weight: .semibold)
        introButton.backgroundColor = UIColor(white: 0.1, alpha: 0.92); introButton.layer.cornerRadius = 21; introButton.layer.borderWidth = 1; introButton.layer.borderColor = UIColor.white.withAlphaComponent(0.2).cgColor; introButton.contentEdgeInsets = UIEdgeInsets(top: 12, left: 18, bottom: 12, right: 18); introButton.isHidden = true
        introButton.translatesAutoresizingMaskIntoConstraints = false; introButton.addTarget(self, action: #selector(skipIntroTapped), for: .touchUpInside); view.addSubview(introButton)
        NSLayoutConstraint.activate([introButton.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -24), introButton.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor, constant: -84)])
        let tap = UITapGestureRecognizer(target: self, action: #selector(toggleControls)); tap.cancelsTouchesInView = false
        view.addGestureRecognizer(tap)
        let down = UISwipeGestureRecognizer(target: self, action: #selector(closeTapped)); down.direction = .down
        view.addGestureRecognizer(down)   // swipe down closes, like Apple's player

        let media = VLCMedia(url: url)
        if start > 5 { media.addOption(":start-time=\(Int(start))") }
        media.addOption(":network-caching=3000")
        player.media = media
        player.drawable = video
        player.delegate = self
        player.play()
        UIApplication.shared.isIdleTimerDisabled = true
        tick = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in self?.refresh() }
        // A source that has not shown a picture after 25 s counts as not starting (the next copy is tried)
        startWatch = Timer.scheduledTimer(withTimeInterval: 25, repeats: false) { [weak self] _ in
            guard let self = self, !self.started else { return }
            self.close(failed: true)
        }
        scheduleHide()
    }

    private func makeButton(_ symbol: String, _ size: CGFloat, _ action: Selector) -> UIButton {
        let b = UIButton(type: .system)
        b.setImage(UIImage(systemName: symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: size, weight: .semibold)), for: .normal)
        b.tintColor = .white; b.addTarget(self, action: action, for: .touchUpInside); b.translatesAutoresizingMaskIntoConstraints = false
        return b
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        cinemaShade.frame = controls.bounds
    }

    private func buildControls() {
        controls.frame = view.bounds; controls.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        controls.backgroundColor = .clear
        cinemaShade.colors = [UIColor.black.withAlphaComponent(0.28).cgColor, UIColor.clear.cgColor,
                              UIColor.clear.cgColor, UIColor.black.withAlphaComponent(0.95).cgColor]
        cinemaShade.locations = [0, 0.20, 0.42, 1]
        cinemaShade.frame = controls.bounds
        controls.layer.insertSublayer(cinemaShade, at: 0)
        view.addSubview(controls)
        let close = makeButton("xmark", 19, #selector(closeTapped))
        close.accessibilityLabel = "Close"
        let audio = makeButton("waveform", 20, #selector(audioTapped)); audioButton = audio; audio.accessibilityLabel = "Audio language"
        let title = UILabel(); title.text = titleText; title.textColor = .white; title.font = .systemFont(ofSize: 29, weight: .semibold)
        title.lineBreakMode = .byTruncatingTail; title.translatesAutoresizingMaskIntoConstraints = false
        let subtitle = UILabel(); subtitle.text = subtitleText; subtitle.textColor = UIColor.white.withAlphaComponent(0.74)
        subtitle.font = .systemFont(ofSize: 14, weight: .medium); subtitle.lineBreakMode = .byTruncatingTail; subtitle.translatesAutoresizingMaskIntoConstraints = false
        let back = makeButton("gobackward.10", 20, #selector(back10)), fwd = makeButton("goforward.10", 20, #selector(fwd10))
        back.accessibilityLabel = "Back 10 seconds"; fwd.accessibilityLabel = "Forward 10 seconds"
        let tv = makeButton("tv", 20, #selector(tvTapped)); tv.accessibilityLabel = "Play on TV"
        let cc = makeButton("captions.bubble", 20, #selector(toggleCaptions)); captionButton = cc
        cc.accessibilityLabel = "English captions"; cc.accessibilityHint = "Hold to adjust timing"
        cc.addGestureRecognizer(UILongPressGestureRecognizer(target: self, action: #selector(captionTiming(_:))))
        playButton.setImage(UIImage(systemName: "pause.fill", withConfiguration: UIImage.SymbolConfiguration(pointSize: 21, weight: .semibold)), for: .normal)
        playButton.tintColor = .black; playButton.backgroundColor = UIColor(white: 0.97, alpha: 1); playButton.layer.cornerRadius = 12
        playButton.accessibilityLabel = "Pause"; playButton.addTarget(self, action: #selector(playPause), for: .touchUpInside); playButton.translatesAutoresizingMaskIntoConstraints = false
        slider.minimumTrackTintColor = .white; slider.maximumTrackTintColor = UIColor(white: 1, alpha: 0.3)
        slider.translatesAutoresizingMaskIntoConstraints = false
        slider.addTarget(self, action: #selector(slideStart), for: .touchDown)
        slider.addTarget(self, action: #selector(slideEnd), for: [.touchUpInside, .touchUpOutside, .touchCancel])
        for label in [timeLabel, remainingLabel] {
            label.textColor = UIColor.white.withAlphaComponent(0.75); label.font = .monospacedDigitSystemFont(ofSize: 13, weight: .medium)
            label.translatesAutoresizingMaskIntoConstraints = false
        }
        [close, audio, title, subtitle, back, playButton, fwd, slider, timeLabel, remainingLabel, tv, cc].forEach { controls.addSubview($0) }
        let g = controls.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            close.leadingAnchor.constraint(equalTo: g.leadingAnchor, constant: 16), close.topAnchor.constraint(equalTo: g.topAnchor, constant: 12),
            audio.trailingAnchor.constraint(equalTo: g.trailingAnchor, constant: -16), audio.centerYAnchor.constraint(equalTo: close.centerYAnchor),
            playButton.leadingAnchor.constraint(equalTo: g.leadingAnchor, constant: 20), playButton.bottomAnchor.constraint(equalTo: g.bottomAnchor, constant: -12),
            playButton.widthAnchor.constraint(equalToConstant: 60), playButton.heightAnchor.constraint(equalToConstant: 44),
            back.leadingAnchor.constraint(equalTo: playButton.trailingAnchor, constant: 10), back.centerYAnchor.constraint(equalTo: playButton.centerYAnchor),
            fwd.leadingAnchor.constraint(equalTo: back.trailingAnchor, constant: 6), fwd.centerYAnchor.constraint(equalTo: playButton.centerYAnchor),
            tv.trailingAnchor.constraint(equalTo: g.trailingAnchor, constant: -20), tv.centerYAnchor.constraint(equalTo: playButton.centerYAnchor),
            cc.trailingAnchor.constraint(equalTo: tv.leadingAnchor, constant: -12), cc.centerYAnchor.constraint(equalTo: playButton.centerYAnchor),
            fwd.trailingAnchor.constraint(lessThanOrEqualTo: cc.leadingAnchor, constant: -8),
            slider.leadingAnchor.constraint(equalTo: g.leadingAnchor, constant: 20), slider.trailingAnchor.constraint(equalTo: g.trailingAnchor, constant: -20),
            slider.bottomAnchor.constraint(equalTo: timeLabel.topAnchor, constant: -2),
            timeLabel.leadingAnchor.constraint(equalTo: slider.leadingAnchor), timeLabel.bottomAnchor.constraint(equalTo: playButton.topAnchor, constant: -9),
            remainingLabel.trailingAnchor.constraint(equalTo: slider.trailingAnchor), remainingLabel.centerYAnchor.constraint(equalTo: timeLabel.centerYAnchor),
            title.leadingAnchor.constraint(equalTo: slider.leadingAnchor), title.trailingAnchor.constraint(equalTo: slider.trailingAnchor),
            subtitle.leadingAnchor.constraint(equalTo: slider.leadingAnchor), subtitle.trailingAnchor.constraint(equalTo: slider.trailingAnchor),
            title.bottomAnchor.constraint(equalTo: subtitle.topAnchor, constant: -3), subtitle.bottomAnchor.constraint(equalTo: slider.topAnchor, constant: -8)
        ])
        for button in [close, audio, back, fwd, cc, tv] {
            NSLayoutConstraint.activate([button.widthAnchor.constraint(equalToConstant: 36), button.heightAnchor.constraint(equalToConstant: 44)])
        }
    }

    private func fmt(_ ms: Int32) -> String {
        let s = Int(max(0, ms)) / 1000, h = s / 3600, m = (s % 3600) / 60, x = s % 60
        return h > 0 ? String(format: "%d:%02d:%02d", h, m, x) : String(format: "%d:%02d", m, x)
    }

    private func refresh() {
        let t = player.time.intValue, len = player.media?.length.intValue ?? 0
        if t > 0 && !started { started = true; spinner.stopAnimating() }
        let now = ProcessInfo.processInfo.systemUptime
        if abs(Double(t) - Double(lastPosition)) > 100 || userPaused || sliding || UIApplication.shared.applicationState != .active { lastAdvance = now; lastPosition = t }
        else if started && !finished && now - lastAdvance > 18 && (player.isPlaying || player.state == .buffering) { close(failed: true); return }
        if !sliding && len > 0 { slider.value = Float(t) / Float(len) }
        timeLabel.text = fmt(t); remainingLabel.text = "−" + fmt(max(0, len - t))
        refreshAudio()
        refreshCaptions()
        refreshIntro(t, len)
    }

    private func showControls(_ visible: Bool) {
        captionBottom?.constant = visible ? -176 : -64
        UIView.animate(withDuration: 0.22) { self.controls.alpha = visible ? 1 : 0; self.view.layoutIfNeeded() }
    }
    @objc private func toggleControls() { showControls(controls.alpha <= 0.5); scheduleHide() }
    private func scheduleHide() {
        hideTimer?.invalidate()
        hideTimer = Timer.scheduledTimer(withTimeInterval: 4, repeats: false) { [weak self] _ in
            guard let self = self, self.player.isPlaying, !self.sliding else { return }
            self.showControls(false)
        }
    }
    @objc private func playPause() {
        if player.isPlaying { userPaused = true; player.pause() } else { userPaused = false; lastAdvance = ProcessInfo.processInfo.systemUptime; player.play() }
        let name = userPaused ? "play.fill" : "pause.fill"
        playButton.setImage(UIImage(systemName: name, withConfiguration: UIImage.SymbolConfiguration(pointSize: 21, weight: .semibold)), for: .normal)
        playButton.accessibilityLabel = userPaused ? "Play" : "Pause"
        scheduleHide()
    }
    @objc private func back10() { player.jumpBackward(10); scheduleHide() }
    @objc private func fwd10() { player.jumpForward(10); scheduleHide() }
    @objc private func slideStart() { sliding = true; hideTimer?.invalidate() }
    @objc private func slideEnd() {
        sliding = false; lastAdvance = ProcessInfo.processInfo.systemUptime
        let len = player.media?.length.intValue ?? 0
        if len > 0 { player.time = VLCTime(int: Int32(Float(len) * slider.value)) }
        scheduleHide()
    }
    @objc private func closeTapped() { close(failed: false) }
    @objc private func tvTapped() { toTv = true; close(failed: false) }

    func mediaPlayerStateChanged(_ aNotification: Notification) {
        switch player.state {
        case .error: DispatchQueue.main.async { self.close(failed: true) }
        case .ended: ended = true; DispatchQueue.main.async { self.close(failed: false) }
        default: break
        }
    }

    private func close(failed: Bool) {
        if finished { return }
        finished = true
        let pos = Double(max(0, player.time.intValue)) / 1000, dur = Double(max(0, player.media?.length.intValue ?? 0)) / 1000
        introTask?.cancel(); introTask = nil
        tick?.invalidate(); hideTimer?.invalidate(); startWatch?.invalidate()
        player.delegate = nil
        player.stop()
        UIApplication.shared.isIdleTimerDisabled = false
        let tv = toTv
        dismiss(animated: true) { self.done(pos, dur, self.ended, failed); _ = tv }
    }
}
