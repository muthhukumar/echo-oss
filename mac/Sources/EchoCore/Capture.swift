import Foundation

/// A key press, already decoded from the `CGEvent` by the app. The raw keystroke stream only ever
/// lives in memory (in a [KeystrokeBuffer]); it is never written to disk.
public enum KeyInput: Sendable, Equatable {
    case text(String)
    case backspace
    case wordBackspace      // Option+Backspace
    case lineBackspace      // Cmd+Backspace
    case enter(shift: Bool, command: Bool)
    /// Arrows, Home/End, Cmd+A, paste, undo, a mouse click: the cursor or the text changed in a way
    /// the buffer can't follow.
    case reset
    /// Shortcuts and keys that don't change the text (Cmd+C, Escape, F-keys…).
    case ignored
}

/// Rebuilds the text from keystrokes when the field's `AXValue` can't be read (some Electron and web
/// fields). Handles backspace, Option+Backspace and Cmd+Backspace.
public struct KeystrokeBuffer: Sendable, Equatable {
    public private(set) var text = ""
    /// False once a reset happened: the field may hold text the buffer never saw.
    public private(set) var complete = true

    public init() {}

    public mutating func apply(_ key: KeyInput) {
        switch key {
        case .text(let s):
            // Control characters other than newline and tab (e.g. from Ctrl+key) don't insert text.
            for ch in s where ch == "\n" || ch == "\t" || !ch.unicodeScalars.allSatisfy({ $0.properties.generalCategory == .control }) {
                text.append(ch)
            }
        case .backspace:
            if !text.isEmpty { text.removeLast() }
        case .wordBackspace:
            while let last = text.last, last.isWhitespace || last.isPunctuation { text.removeLast() }
            while let last = text.last, !last.isWhitespace, !last.isPunctuation { text.removeLast() }
        case .lineBackspace:
            if let nl = text.lastIndex(of: "\n") { text = String(text[...nl]) } else { text = "" }
        case .enter(let shift, _):
            if shift { text.append("\n") }
        case .reset:
            if !text.isEmpty { complete = false }
            text = ""
        case .ignored:
            break
        }
    }

    public mutating func clear() {
        text = ""
        complete = true
    }
}

public enum CaptureMethod: String, Sendable { case fieldRead = "field-read", reconstructed }

public enum Trigger: String, Sendable {
    /// Return / Enter and the field was cleared: the message was sent. Uploaded right away.
    case sent
    /// Focus moved to another field or app with text left in the field.
    case focusLost
    /// 20 s without typing.
    case idle
}

/// A message ready for the filters.
public struct Candidate: Sendable, Equatable {
    public let text: String
    public let method: CaptureMethod
    public let trigger: Trigger
    public let backspaces: Int
    public let durationMs: Int
}

/// One focused text field from the first key typed in it until focus leaves it. Pure state: the app
/// feeds it keys and Accessibility reads, and asks it for the text at a commit trigger.
public struct CaptureSession: Sendable {
    public let fieldKey: Int
    public let bundleId: String
    public let appName: String

    public private(set) var buffer = KeystrokeBuffer()
    /// Text that was in the field before typing started (a reply above a quote, a draft). Not ours.
    public private(set) var baseline: String?
    /// The last `AXValue` read, and what the buffer held when that read was asked for.
    public private(set) var shadow: String?
    private var bufferAtShadow = ""
    private var resetSinceShadow = false
    public private(set) var axUnavailable = false

    public private(set) var keys = 0
    public private(set) var backspaces = 0
    private var firstKeyAt: Date?
    public private(set) var lastKeyAt: Date?

    public init(fieldKey: Int, bundleId: String, appName: String) {
        self.fieldKey = fieldKey
        self.bundleId = bundleId
        self.appName = appName
    }

    /// True if something was typed since the last capture.
    public var hasTyping: Bool { keys > 0 }

    public mutating func typed(_ key: KeyInput, at now: Date) {
        if case .ignored = key { return }
        if case .reset = key { resetSinceShadow = true }
        buffer.apply(key)
        switch key {
        case .text, .backspace, .wordBackspace, .lineBackspace, .enter:
            keys += 1
            if firstKeyAt == nil { firstKeyAt = now }
            lastKeyAt = now
        default: break
        }
        if case .backspace = key { backspaces += 1 }
        if case .wordBackspace = key { backspaces += 1 }
        if case .lineBackspace = key { backspaces += 1 }
    }

    /// An `AXValue` read finished. [bufferAtRequest] is `buffer.text` when the read was asked for;
    /// nil value means the field has no readable value.
    public mutating func observed(_ value: String?, bufferAtRequest: String) {
        guard let value else {
            axUnavailable = true
            return
        }
        axUnavailable = false
        if baseline == nil {
            // The first read happens just after the first keys landed: whatever is left once those
            // are taken off the end was already in the field.
            var b = value
            if !bufferAtRequest.isEmpty {
                if b.hasSuffix(bufferAtRequest) { b.removeLast(bufferAtRequest.count) }       // typing at the end
                else if b.hasPrefix(bufferAtRequest) { b.removeFirst(bufferAtRequest.count) } // above a quote
            }
            baseline = b
        }
        shadow = value
        bufferAtShadow = bufferAtRequest
        resetSinceShadow = false
    }

    /// The field's text right now, best guess: the last read plus whatever was typed after it.
    func bestText(current: String?) -> (String, CaptureMethod)? {
        if let current, !current.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return (current, .fieldRead)
        }
        if let shadow, !shadow.isEmpty {
            // The app cleared the field (it sent the message) before we could read it again. Add the
            // keys typed since the last read, if the buffer can vouch for them.
            if !resetSinceShadow, buffer.text.hasPrefix(bufferAtShadow) {
                return (shadow + buffer.text.dropFirst(bufferAtShadow.count), .fieldRead)
            }
            return (shadow, .fieldRead)
        }
        if (axUnavailable || shadow == nil), !buffer.text.isEmpty {
            return (buffer.text, .reconstructed)
        }
        return nil
    }

    /// What Return did: sent the message (the field emptied or changed) or added a new line (the
    /// field still holds the text, as in Notes or a mail body). [before] is the read at Return,
    /// [after] a read ~350 ms later.
    public static func enterSent(before: String?, after: String?) -> Bool {
        guard let after else { return true }               // field gone, or not readable: assume sent
        let a = after.trimmingCharacters(in: .whitespacesAndNewlines)
        if a.isEmpty { return true }
        guard let before else { return true }
        let b = before.trimmingCharacters(in: .whitespacesAndNewlines)
        if b.isEmpty { return false }                      // nothing there to send
        return !a.hasPrefix(b)
    }

    /// The text to capture at a trigger, or nil if there is nothing new that we typed.
    /// [current] is a fresh `AXValue` read (nil if unavailable or already cleared).
    public mutating func commit(current: String?, trigger: Trigger, at now: Date) -> Candidate? {
        defer { if trigger != .idle { restart(fieldNow: trigger == .sent ? "" : current) } }
        guard hasTyping, let (full, method) = bestText(current: current) else { return nil }
        guard let text = ours(full, method: method) else { return nil }
        let started = firstKeyAt ?? now
        return Candidate(text: text, method: method, trigger: trigger, backspaces: backspaces,
                         durationMs: max(0, Int(((lastKeyAt ?? now).timeIntervalSince(started)) * 1000)))
    }

    /// Takes off text that was in the field before we typed. If it can't be separated, falls back to
    /// the keystroke buffer when that saw everything, or gives up.
    func ours(_ full: String, method: CaptureMethod) -> String? {
        guard method == .fieldRead, let base = baseline?.trimmingCharacters(in: .whitespacesAndNewlines), !base.isEmpty else {
            return full
        }
        let f = full.trimmingCharacters(in: .whitespacesAndNewlines)
        if f.hasPrefix(base) { return String(f.dropFirst(base.count)) }
        if f.hasSuffix(base) { return String(f.dropLast(base.count)) }
        if buffer.complete, !buffer.text.isEmpty { return buffer.text }
        return nil
    }

    /// After a capture: the field now holds [fieldNow] (empty after a send), which is not ours.
    mutating func restart(fieldNow: String?) {
        buffer.clear()
        baseline = fieldNow
        shadow = fieldNow
        bufferAtShadow = ""
        resetSinceShadow = false
        keys = 0
        backspaces = 0
        firstKeyAt = nil
        lastKeyAt = nil
    }
}
