import AppKit
import EchoCore
import Foundation
import ServiceManagement

/// Settings kept on this Mac (UserDefaults). The filters default to `capture-rules.json`.
struct MacSettings: Codable, Equatable {
    var minWords: Int
    var englishPercent: Int
    var denied: [String] = []
    var undenied: [String] = []
    var pause: Pause = .none
    var onboarded = false
    var mcpDir: String = NSHomeDirectory() + "/workspace/apps/echo/mcp"

    static let key = "settings.v1"

    static func load(rules: CaptureRules) -> MacSettings {
        if let d = UserDefaults.standard.data(forKey: key), let s = try? JSONDecoder().decode(MacSettings.self, from: d) { return s }
        return MacSettings(minWords: rules.minWords, englishPercent: Int((rules.englishRatio * 100).rounded()))
    }

    func save() {
        if let d = try? JSONEncoder().encode(self) { UserDefaults.standard.set(d, forKey: Self.key) }
    }
}

@MainActor
final class AppModel: ObservableObject {
    @Published var settings: MacSettings { didSet { if settings != oldValue { settingsChanged(oldValue) } } }
    @Published private(set) var accessibility = Permissions.accessibility
    @Published private(set) var inputMonitoring = Permissions.inputMonitoring
    @Published private(set) var trackerRunning = false
    @Published private(set) var field = Tracker.FieldState.none
    @Published private(set) var recent: [Entry] = []
    @Published private(set) var todayCaptured = 0
    @Published private(set) var todayLocal = 0
    @Published private(set) var sync = SyncService.Status()
    @Published private(set) var lastOutcome: String?
    @Published private(set) var runnerOutput: String?
    @Published private(set) var runnerRunning = false
    @Published var signInError: String?
    @Published private(set) var launchAtLogin = SMAppService.mainApp.status == .enabled
    @Published private(set) var now = Date()

    let rules: CaptureRules
    let words: WordList
    let store: EntryStore
    let recorder: Recorder
    let tracker: Tracker
    let syncService: SyncService
    let firebase: FirebaseConfig?
    private let signInFlow = GoogleSignIn()
    private var timer: Timer?
    private var permissionTimer: Timer?

    init() {
        let res = Bundle.main.resourceURL!
        rules = try! CaptureRules.parse(Data(contentsOf: res.appendingPathComponent("capture-rules.json")))
        words = WordList(text: (try? String(contentsOf: res.appendingPathComponent("en_words.txt"), encoding: .utf8)) ?? "")
        let s = MacSettings.load(rules: rules)
        settings = s
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Echo")
        store = try! EntryStore(path: dir.appendingPathComponent("echo.sqlite").path)
        let filter = try! EntryFilter(rules: rules, wordList: words, minWords: s.minWords, englishRatio: Double(s.englishPercent) / 100)
        recorder = Recorder(store: store, filter: filter, device: Host.current().localizedName ?? "Mac")
        firebase = try? FirebaseConfig(plist: res.appendingPathComponent("GoogleService-Info.plist"))
        syncService = SyncService(store: store, config: firebase)
        tracker = Tracker(recorder: recorder, config: Self.trackerConfig(s, rules))

        tracker.onOutcome = { [weak self] o in Task { @MainActor in self?.captured(o) } }
        tracker.onField = { [weak self] f in Task { @MainActor in self?.field = f } }
        Task { await syncService.observe { [weak self] st in Task { @MainActor in self?.sync = st } } }

        refresh()
        startTrackerIfAllowed()
        timer = Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.tick() }
        }
        Task { await syncService.run() }
    }

    static func trackerConfig(_ s: MacSettings, _ rules: CaptureRules) -> Tracker.Config {
        Tracker.Config(apps: AppPolicy(defaults: Set(rules.mac.denyBundleIds), denied: Set(s.denied), undenied: Set(s.undenied)),
                       browsers: Set(rules.mac.browserBundleIds), pause: s.pause)
    }

    var policy: AppPolicy { Self.trackerConfig(settings, rules).apps }
    var permissionsOK: Bool { accessibility && inputMonitoring }
    var paused: Bool { settings.pause.isPaused(at: now) }
    var signedIn: Bool { sync.email != nil }

    private func settingsChanged(_ old: MacSettings) {
        settings.save()
        tracker.update(Self.trackerConfig(settings, rules))
        if settings.minWords != old.minWords || settings.englishPercent != old.englishPercent {
            let f = try! EntryFilter(rules: rules, wordList: words, minWords: settings.minWords,
                                     englishRatio: Double(settings.englishPercent) / 100)
            tracker.updateFilter(f)
        }
    }

    private func tick() {
        now = Date()
        if case .until(let d) = settings.pause, d <= now { settings.pause = .none }
        refresh()
        Task { await syncService.run() }
    }

    func refresh() {
        recent = (try? store.recent(limit: 10)) ?? []
        let start = Calendar.current.startOfDay(for: Date())
        todayCaptured = (try? store.entriesCount(since: start)) ?? 0
        todayLocal = (try? store.dayCount(day: Recorder.day(Date()), kind: "local")) ?? 0
        launchAtLogin = SMAppService.mainApp.status == .enabled
    }

    private func captured(_ o: Recorder.Outcome) {
        switch o {
        case .saved(let e):
            lastOutcome = "Captured from \(e.appName)"
            refresh()
            Task { await syncService.run() }
        case .duplicate: lastOutcome = "Already captured"
        case .local: lastOutcome = "Kept on this Mac (not English)"; refresh()
        case .skipped(let r): lastOutcome = "Skipped (\(r))"
        }
    }

    // MARK: permissions

    func startTrackerIfAllowed() {
        accessibility = Permissions.accessibility
        inputMonitoring = Permissions.inputMonitoring
        if permissionsOK, !tracker.isRunning { tracker.start() }
        trackerRunning = tracker.isRunning
        if !permissionsOK || !trackerRunning {
            // Keep looking until both are granted (System Settings doesn't tell us).
            if permissionTimer == nil {
                permissionTimer = Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in
                    Task { @MainActor in self?.startTrackerIfAllowed() }
                }
            }
        } else {
            permissionTimer?.invalidate()
            permissionTimer = nil
        }
    }

    // MARK: actions

    func pause(_ p: Pause) {
        settings.pause = p
        now = Date()
    }

    func delete(_ e: Entry) {
        try? store.delete(e.id)
        refresh()
        Task { await syncService.run() }
    }

    func syncNow() { Task { await syncService.run() } }

    func signIn(from window: NSWindow?) {
        guard let firebase else { signInError = "GoogleService-Info.plist is missing from the app."; return }
        signInError = nil
        Task {
            do {
                let s = try await signInFlow.signIn(auth: FirebaseAuthREST(config: firebase), from: window)
                await syncService.signedIn(s)
                await syncService.run()
            } catch {
                let ns = error as NSError
                if ns.domain == "com.apple.AuthenticationServices.WebAuthenticationSession" && ns.code == 1 { return } // cancelled
                signInError = "\(error)"
            }
        }
    }

    func signOut() { Task { await syncService.signOut() } }

    func setLaunchAtLogin(_ on: Bool) {
        do {
            if on { try SMAppService.mainApp.register() } else { try SMAppService.mainApp.unregister() }
        } catch {
            NSLog("Echo: login item: \(error)")
        }
        launchAtLogin = SMAppService.mainApp.status == .enabled
    }

    func setDenied(_ id: String, _ deny: Bool) {
        var p = policy
        p.setDenied(id, deny)
        settings.denied = p.denied.sorted()
        settings.undenied = p.undenied.sorted()
    }

    // MARK: "Correct now"

    var runnerInstalled: Bool {
        FileManager.default.fileExists(atPath: settings.mcpDir + "/runner/main.ts")
            && FileManager.default.fileExists(atPath: settings.mcpDir + "/node_modules")
    }

    /// Runs the MCP runner CLI (local LLM) in a login shell so node and npm are on PATH.
    func correctNow() {
        guard runnerInstalled, !runnerRunning else { return }
        runnerRunning = true
        runnerOutput = nil
        let dir = settings.mcpDir
        Task.detached {
            let p = Process()
            p.executableURL = URL(fileURLWithPath: "/bin/zsh")
            p.arguments = ["-lc", "cd \"$ECHO_MCP_DIR\" && npm run --silent runner 2>&1 | tail -n 20"]
            var env = ProcessInfo.processInfo.environment
            env["ECHO_MCP_DIR"] = dir
            p.environment = env
            let pipe = Pipe()
            p.standardOutput = pipe
            p.standardError = pipe
            var out = ""
            do {
                try p.run()
                let data = pipe.fileHandleForReading.readDataToEndOfFile()
                p.waitUntilExit()
                out = String(decoding: data, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
                if p.terminationStatus != 0 { out = "Exited with \(p.terminationStatus)\n" + out }
            } catch {
                out = "Couldn't start the runner: \(error)"
            }
            let result = out.isEmpty ? "Done" : out
            await MainActor.run {
                self.runnerRunning = false
                self.runnerOutput = result
            }
        }
    }
}
