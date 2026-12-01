import Foundation

/// Turns a [Candidate] into a queued entry: filters, dedupe (same text from the same app within 10
/// minutes is saved once) and replacing a draft with the finished message.
public final class Recorder: @unchecked Sendable {
    public enum Outcome: Sendable, Equatable {
        case saved(Entry)
        case duplicate
        /// Counted for today, text not stored (e.g. mostly Tanglish).
        case local
        case skipped(String)
    }

    public let store: EntryStore
    public var filter: EntryFilter
    let device: String
    let clock: @Sendable () -> Date
    /// How long a draft (captured on idle or focus loss) waits before upload.
    public var draftDelay: TimeInterval = 5 * 60
    private var drafts: [Int: (id: String, text: String)] = [:]
    private let lock = NSLock()

    public init(store: EntryStore, filter: EntryFilter, device: String, clock: @escaping @Sendable () -> Date = Date.init) {
        self.store = store
        self.filter = filter
        self.device = device
        self.clock = clock
    }

    public func record(_ c: Candidate, bundleId: String, appName: String, fieldKey: Int) throws -> Outcome {
        lock.lock(); defer { lock.unlock() }
        let now = clock()
        let v = filter.check(c.text)
        switch v.kind {
        case .skip:
            return .skipped(v.reason ?? "skip")
        case .local:
            try store.count(day: Self.day(now), kind: "local")
            return .local
        case .upload:
            break
        }
        // The finished message replaces the draft captured earlier in the same field, if that draft
        // hasn't been uploaded yet.
        if let d = drafts[fieldKey], v.text.hasPrefix(d.text.trimmingCharacters(in: .whitespacesAndNewlines)) {
            try store.deleteIfUnsynced(d.id)
            drafts[fieldKey] = nil
        }
        let hash = EntryFilter.hash(v.text)
        let window = TimeInterval(filter.rules.dedupeMinutes * 60)
        if try store.hasDuplicate(appId: bundleId, hash: hash, since: now.addingTimeInterval(-window)) {
            return .duplicate
        }
        let e = Entry(text: v.text, appId: bundleId, appName: appName, device: device, createdAt: now,
                      wordCount: v.wordCount, englishScore: (v.englishScore * 1000).rounded() / 1000, hash: hash,
                      backspaces: c.backspaces, tappedWords: v.wordCount, durationMs: c.durationMs,
                      captureMethod: c.method, readyAt: c.trigger == .sent ? now : now.addingTimeInterval(draftDelay))
        try store.insert(e)
        if c.trigger == .sent { drafts[fieldKey] = nil } else { drafts[fieldKey] = (e.id, v.text) }
        return .saved(e)
    }

    public static func day(_ d: Date) -> String {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: d)
    }
}

/// Capture pause: for 1 hour, until tomorrow, or until resumed.
public enum Pause: Codable, Sendable, Equatable {
    case none
    case until(Date)
    case indefinitely

    public func isPaused(at now: Date) -> Bool {
        switch self {
        case .none: return false
        case .indefinitely: return true
        case .until(let d): return now < d
        }
    }

    public static func oneHour(from now: Date) -> Pause { .until(now.addingTimeInterval(3600)) }

    public static func untilTomorrow(from now: Date, calendar: Calendar = .current) -> Pause {
        let start = calendar.startOfDay(for: now)
        return .until(calendar.date(byAdding: .day, value: 1, to: start)!)
    }
}
