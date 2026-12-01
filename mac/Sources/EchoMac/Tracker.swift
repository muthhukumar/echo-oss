import AppKit
import ApplicationServices
import EchoCore

/// Watches key-downs with a listen-only event tap only to know *when* a message is finished, then
/// reads the finished text from the focused field through Accessibility. Keystrokes live in memory
/// in the current [CaptureSession] and are dropped after each commit; they never touch the disk.
///
/// Threads: the tap runs on its own thread and only decodes events; all session state and every
/// Accessibility call live on `queue`.
final class Tracker: @unchecked Sendable {
    struct Config: Sendable {
        var apps: AppPolicy
        var browsers: Set<String>
        var pause: Pause
    }

    enum FieldState: Sendable, Equatable {
        case none
        case capturing(String)       // app name
        case blocked(FieldVerdict, String)
    }

    let recorder: Recorder
    private let queue = DispatchQueue(label: "echo.capture", qos: .userInitiated)
    private var tap: CFMachPort?
    private var tapLoop: CFRunLoop?

    // State below is only touched on `queue`.
    private var config: Config
    private var session: CaptureSession?
    private var element: AXUIElement?
    private var blockedElement: AXUIElement?
    /// Set when the session has no field element and is keyed on the app (Electron without AX).
    private var appLevelPid: pid_t?
    private var focusDirty = true
    private var frontPid: pid_t?
    private var manualAXDone = Set<pid_t>()
    private var readWork: DispatchWorkItem?
    private var idleWork: DispatchWorkItem?
    /// Keys that arrive while we wait to see what Return did; replayed afterwards.
    private var held: [KeyInput]?
    private var fieldState = FieldState.none { didSet { if fieldState != oldValue { onField(fieldState) } } }

    var onOutcome: @Sendable (Recorder.Outcome) -> Void = { _ in }
    var onField: @Sendable (FieldState) -> Void = { _ in }

    static let idleSeconds: TimeInterval = 20
    static let readDelay: TimeInterval = 0.3
    static let enterCheckDelay: TimeInterval = 0.35

    init(recorder: Recorder, config: Config) {
        self.recorder = recorder
        self.config = config
        _ = AX.systemWide
    }

    func update(_ c: Config) { queue.async { self.config = c; self.focusDirty = true } }

    func updateFilter(_ f: EntryFilter) { queue.async { self.recorder.filter = f } }

    var isRunning: Bool { tap != nil }

    // MARK: event tap

    /// Starts the tap. Fails (false) without the Input Monitoring permission.
    @discardableResult
    func start() -> Bool {
        if tap != nil { return true }
        let mask: CGEventMask = (1 << CGEventType.keyDown.rawValue) | (1 << CGEventType.leftMouseDown.rawValue)
            | (1 << CGEventType.rightMouseDown.rawValue)
        let me = Unmanaged.passUnretained(self).toOpaque()
        guard let port = CGEvent.tapCreate(tap: .cgSessionEventTap, place: .tailAppendEventTap, options: .listenOnly,
                                           eventsOfInterest: mask, callback: tapCallback, userInfo: me) else { return false }
        tap = port
        let ready = DispatchSemaphore(value: 0)
        let t = Thread { [weak self] in
            guard let self else { return }
            let src = CFMachPortCreateRunLoopSource(nil, port, 0)
            self.tapLoop = CFRunLoopGetCurrent()
            CFRunLoopAddSource(CFRunLoopGetCurrent(), src, .commonModes)
            CGEvent.tapEnable(tap: port, enable: true)
            ready.signal()
            CFRunLoopRun()
        }
        t.name = "echo.eventtap"
        t.qualityOfService = .userInteractive
        t.start()
        ready.wait()

        let nc = NSWorkspace.shared.notificationCenter
        nc.addObserver(forName: NSWorkspace.didActivateApplicationNotification, object: nil, queue: nil) { [weak self] n in
            let app = n.userInfo?[NSWorkspace.applicationUserInfoKey] as? NSRunningApplication
            let pid = app?.processIdentifier
            self?.queue.async { self?.appActivated(pid) }
        }
        nc.addObserver(forName: NSWorkspace.willSleepNotification, object: nil, queue: nil) { [weak self] _ in
            self?.queue.async { self?.commitCurrent(.focusLost) }
        }
        let pid = NSWorkspace.shared.frontmostApplication?.processIdentifier
        queue.async { self.appActivated(pid) }
        return true
    }

    fileprivate func reenable() {
        if let tap { CGEvent.tapEnable(tap: tap, enable: true) }
    }

    fileprivate func received(_ type: CGEventType, _ event: CGEvent) {
        let now = Date()
        switch type {
        case .leftMouseDown, .rightMouseDown:
            queue.async { self.clicked(at: now) }
        case .keyDown:
            let key = Self.decode(event)
            queue.async { self.keyDown(key, at: now) }
        default:
            break
        }
    }

    /// Key code + modifiers → what it does to the text.
    static func decode(_ e: CGEvent) -> KeyInput {
        let code = Int(e.getIntegerValueField(.keyboardEventKeycode))
        let f = e.flags
        let cmd = f.contains(.maskCommand), opt = f.contains(.maskAlternate)
        let ctrl = f.contains(.maskControl), shift = f.contains(.maskShift)
        switch code {
        case 36, 76: return .enter(shift: shift, command: cmd)           // Return, keypad Enter
        case 51:                                                         // Delete (backspace)
            if cmd { return .lineBackspace }
            if opt { return .wordBackspace }
            return ctrl ? .reset : .backspace
        case 117, 48, 115, 119, 116, 121, 123, 124, 125, 126:             // fwd delete, Tab, Home/End/PgUp/PgDn, arrows
            return .reset
        case 53: return .ignored                                         // Escape
        default: break
        }
        if cmd {
            // Cmd+A, Cmd+V (paste: we don't read the clipboard), Cmd+X, Cmd+Z: the text changed in a way the
            // buffer can't follow. Other shortcuts don't type.
            return [0, 9, 7, 6, 16].contains(code) ? .reset : .ignored
        }
        if ctrl { return .reset }                                        // Emacs-style cursor moves
        var len = 0
        var chars = [UniChar](repeating: 0, count: 8)
        e.keyboardGetUnicodeString(maxStringLength: 8, actualStringLength: &len, unicodeString: &chars)
        guard len > 0 else { return .ignored }
        let s = String(utf16CodeUnits: chars, count: len)
        // Function keys come through as private-use characters.
        if s.unicodeScalars.allSatisfy({ (0xF700...0xF8FF).contains($0.value) }) { return .ignored }
        return .text(s)
    }

    // MARK: on the queue

    private func appActivated(_ pid: pid_t?) {
        commitCurrent(.focusLost)
        frontPid = pid
        focusDirty = true
        if let pid, !manualAXDone.contains(pid) {
            manualAXDone.insert(pid)
            AX.enableManualAccessibility(pid: pid)
        }
    }

    private func clicked(at now: Date) {
        session?.typed(.reset, at: now)
        focusDirty = true
        // A click may move focus to another field: if so, the old field's text is finished.
        queue.asyncAfter(deadline: .now() + 0.25) { [weak self] in self?.refreshFocus() }
    }

    private func keyDown(_ key: KeyInput, at now: Date) {
        if held != nil { held?.append(key); return }
        if case .ignored = key { focusDirty = true; return }   // Cmd+L, Cmd+T… may move focus
        if focusDirty || session == nil { refreshFocus() }
        if case .reset = key { focusDirty = true }
        guard var s = session, let el = element else { return }
        let first = !s.hasTyping && s.shadow == nil
        s.typed(key, at: now)
        session = s
        scheduleIdle()
        if case .enter(let shift, _) = key, !shift {
            enter(el)
            return
        }
        if first { read(el) } else { scheduleRead(el) }
    }

    /// Finds the focused field; if it changed, finishes the old one and starts a session for the new
    /// one when the privacy rules allow it.
    private func refreshFocus() {
        focusDirty = false
        let el = AX.focused(frontPid: frontPid)
        if let el, let cur = element, CFEqual(el, cur) { return }
        if el == nil, session != nil, appLevelPid != nil, appLevelPid == frontPid { return }
        if let el, let b = blockedElement, CFEqual(el, b), session == nil { return }
        commitCurrent(.focusLost)
        element = nil
        appLevelPid = nil
        blockedElement = nil
        session = nil

        let pid = el.flatMap(AX.pid) ?? frontPid
        let app = pid.flatMap { NSRunningApplication(processIdentifier: $0) }
        let bundle = app?.bundleIdentifier
        let name = app?.localizedName ?? bundle ?? "Unknown"
        let info = el.map(AX.info)
        let verdict = FieldPolicy.decide(bundleId: bundle, field: info, secureInput: AX.secureInputOn, apps: config.apps,
                                         browsers: config.browsers, paused: config.pause.isPaused(at: Date()))
        guard verdict == .capture, let bundle else {
            blockedElement = el
            fieldState = el == nil && verdict == .capture ? .none : .blocked(verdict, name)
            return
        }
        // No AX element at all (some Electron fields): key the session on the app instead.
        let key = el.map { Int(bitPattern: UInt(CFHash($0))) } ?? Int(pid ?? 0)
        element = el ?? AXUIElementCreateApplication(pid ?? 0)
        appLevelPid = el == nil ? pid : nil
        session = CaptureSession(fieldKey: key, bundleId: bundle, appName: name)
        fieldState = .capturing(name)
    }

    private func read(_ el: AXUIElement) {
        guard var s = session else { return }
        s.observed(AX.value(el), bufferAtRequest: s.buffer.text)
        session = s
    }

    private func scheduleRead(_ el: AXUIElement) {
        readWork?.cancel()
        let w = DispatchWorkItem { [weak self] in self?.read(el) }
        readWork = w
        queue.asyncAfter(deadline: .now() + Self.readDelay, execute: w)
    }

    private func scheduleIdle() {
        idleWork?.cancel()
        let w = DispatchWorkItem { [weak self] in self?.commitCurrent(.idle) }
        idleWork = w
        queue.asyncAfter(deadline: .now() + Self.idleSeconds, execute: w)
    }

    /// Return: read now (chat apps clear the field right away, so this may already be empty; the
    /// session then uses its last read), look again shortly after, and capture only if the message
    /// left the field. A newline in a notes or mail body keeps the session going.
    private func enter(_ el: AXUIElement) {
        readWork?.cancel()
        let before = AX.value(el)
        held = []
        queue.asyncAfter(deadline: .now() + Self.enterCheckDelay) { [weak self] in
            guard let self else { return }
            let after = AX.value(el)
            let shadowBefore = (before?.isEmpty ?? true) ? self.session?.shadow : before
            let isSent = self.session != nil && CaptureSession.enterSent(before: shadowBefore, after: after)
            if isSent {
                self.commitCurrent(.sent, current: before)
            } else if var s = self.session {
                s.observed(after, bufferAtRequest: s.buffer.text)
                self.session = s
            }
            let replay = self.held ?? []
            self.held = nil
            for k in replay { self.keyDown(k, at: Date()) }
        }
    }

    /// Finishes the current field. [current] defaults to a fresh read.
    private func commitCurrent(_ trigger: Trigger, current: String?? = nil) {
        guard var s = session, s.hasTyping else { return }
        if trigger != .sent { idleWork?.cancel() }
        readWork?.cancel()
        let value: String? = current ?? element.flatMap(AX.value)
        // Paused or secure input turned on since the session started: drop it.
        let blocked = config.pause.isPaused(at: Date()) || AX.secureInputOn
        let c = s.commit(current: value, trigger: trigger, at: Date())
        session = s
        guard let c, !blocked else { return }
        do {
            let outcome = try recorder.record(c, bundleId: s.bundleId, appName: s.appName, fieldKey: s.fieldKey)
            onOutcome(outcome)
        } catch {
            NSLog("Echo: record failed: \(error)")
        }
    }
}

private func tapCallback(proxy: CGEventTapProxy, type: CGEventType, event: CGEvent, refcon: UnsafeMutableRawPointer?) -> Unmanaged<CGEvent>? {
    guard let refcon else { return Unmanaged.passUnretained(event) }
    let tracker = Unmanaged<Tracker>.fromOpaque(refcon).takeUnretainedValue()
    if type == .tapDisabledByTimeout || type == .tapDisabledByUserInput {
        tracker.reenable()
    } else {
        tracker.received(type, event)
    }
    return Unmanaged.passUnretained(event)
}
