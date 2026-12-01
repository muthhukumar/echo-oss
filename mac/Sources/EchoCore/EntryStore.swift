import Foundation
import SQLite3

/// One captured message in the local queue (same fields Android uploads).
public struct Entry: Sendable, Equatable, Identifiable {
    public var id: String
    public var text: String
    public var appId: String
    public var appName: String
    public var device: String
    public var createdAt: Date
    public var wordCount: Int
    public var englishScore: Double
    public var hash: String
    public var backspaces: Int
    public var tappedWords: Int
    public var durationMs: Int
    public var captureMethod: CaptureMethod
    /// Not uploaded before this time, so a draft captured on idle or focus loss can still be replaced
    /// by the finished message.
    public var readyAt: Date
    public var syncedAt: Date?

    public init(id: String = UUID().uuidString.lowercased(), text: String, appId: String, appName: String, device: String,
                createdAt: Date, wordCount: Int, englishScore: Double, hash: String, backspaces: Int,
                tappedWords: Int, durationMs: Int, captureMethod: CaptureMethod, readyAt: Date, syncedAt: Date? = nil) {
        self.id = id; self.text = text; self.appId = appId; self.appName = appName; self.device = device
        self.createdAt = createdAt; self.wordCount = wordCount; self.englishScore = englishScore; self.hash = hash
        self.backspaces = backspaces; self.tappedWords = tappedWords; self.durationMs = durationMs
        self.captureMethod = captureMethod; self.readyAt = readyAt; self.syncedAt = syncedAt
    }
}

public struct StoreError: Error, CustomStringConvertible {
    public let description: String
}

/// The local SQLite queue: committed entries until they are synced (kept afterwards for the menu's
/// list and dedupe), per-day counts of messages kept local, and deletes still to send to Firestore.
/// Raw keystrokes never come here.
public final class EntryStore: @unchecked Sendable {
    private var db: OpaquePointer?
    private let lock = NSRecursiveLock()

    /// [path] nil = in memory (tests).
    public init(path: String?) throws {
        let p = path ?? ":memory:"
        if let path {
            try FileManager.default.createDirectory(atPath: (path as NSString).deletingLastPathComponent,
                                                    withIntermediateDirectories: true,
                                                    attributes: [.posixPermissions: 0o700])
        }
        guard sqlite3_open_v2(p, &db, SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX, nil) == SQLITE_OK else {
            throw StoreError(description: "can't open \(p)")
        }
        if let path { chmod(path, 0o600) }
        try exec("""
            PRAGMA journal_mode=WAL;
            CREATE TABLE IF NOT EXISTS entry(
              id TEXT PRIMARY KEY, text TEXT NOT NULL, app_id TEXT NOT NULL, app_name TEXT NOT NULL,
              device TEXT NOT NULL, created_at REAL NOT NULL, word_count INTEGER NOT NULL,
              english_score REAL NOT NULL, hash TEXT NOT NULL, backspaces INTEGER NOT NULL,
              tapped_words INTEGER NOT NULL, duration_ms INTEGER NOT NULL, capture_method TEXT NOT NULL,
              ready_at REAL NOT NULL, synced_at REAL);
            CREATE INDEX IF NOT EXISTS entry_hash ON entry(app_id, hash, created_at);
            CREATE INDEX IF NOT EXISTS entry_unsynced ON entry(synced_at, ready_at);
            CREATE TABLE IF NOT EXISTS capture_day(day TEXT NOT NULL, kind TEXT NOT NULL, count INTEGER NOT NULL,
              PRIMARY KEY(day, kind));
            CREATE TABLE IF NOT EXISTS pending_delete(id TEXT PRIMARY KEY);
            """)
    }

    deinit { sqlite3_close(db) }

    // MARK: entries

    public func insert(_ e: Entry) throws {
        try run("""
            INSERT INTO entry(id,text,app_id,app_name,device,created_at,word_count,english_score,hash,backspaces,
              tapped_words,duration_ms,capture_method,ready_at,synced_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """, [e.id, e.text, e.appId, e.appName, e.device, e.createdAt, e.wordCount, e.englishScore, e.hash,
                  e.backspaces, e.tappedWords, e.durationMs, e.captureMethod.rawValue, e.readyAt, e.syncedAt])
    }

    /// Same text from the same app since [since] (the dedupe window).
    public func hasDuplicate(appId: String, hash: String, since: Date) throws -> Bool {
        try query("SELECT 1 FROM entry WHERE app_id=? AND hash=? AND created_at>=? LIMIT 1", [appId, hash, since]) { _ in true }.first ?? false
    }

    public func get(_ id: String) throws -> Entry? {
        try query("SELECT \(Self.cols) FROM entry WHERE id=?", [id], Self.row).first
    }

    /// Deletes an entry that hasn't been uploaded yet. False if it was already uploaded (or gone).
    @discardableResult
    public func deleteIfUnsynced(_ id: String) throws -> Bool {
        try run("DELETE FROM entry WHERE id=? AND synced_at IS NULL", [id])
        return changes() > 0
    }

    /// Deletes an entry; if it was uploaded, queues the Firestore delete.
    public func delete(_ id: String) throws {
        try transaction {
            let synced = try query("SELECT synced_at IS NOT NULL FROM entry WHERE id=?", [id]) { sqlite3_column_int($0, 0) == 1 }.first ?? false
            try run("DELETE FROM entry WHERE id=?", [id])
            if synced { try run("INSERT OR IGNORE INTO pending_delete(id) VALUES(?)", [id]) }
        }
    }

    public func unsynced(readyBy: Date, limit: Int = 50) throws -> [Entry] {
        try query("SELECT \(Self.cols) FROM entry WHERE synced_at IS NULL AND ready_at<=? ORDER BY created_at LIMIT ?",
                  [readyBy, limit], Self.row)
    }

    public func unsyncedCount() throws -> Int {
        try query("SELECT COUNT(*) FROM entry WHERE synced_at IS NULL", []) { Int(sqlite3_column_int64($0, 0)) }.first ?? 0
    }

    /// Earliest time a queued entry becomes ready, if any is waiting.
    public func nextReadyAt() throws -> Date? {
        try query("SELECT MIN(ready_at) FROM entry WHERE synced_at IS NULL", []) {
            sqlite3_column_type($0, 0) == SQLITE_NULL ? nil : Date(timeIntervalSince1970: sqlite3_column_double($0, 0))
        }.first ?? nil
    }

    public func markSynced(_ id: String, at: Date) throws {
        try run("UPDATE entry SET synced_at=? WHERE id=?", [at, id])
    }

    public func recent(limit: Int = 10) throws -> [Entry] {
        try query("SELECT \(Self.cols) FROM entry ORDER BY created_at DESC LIMIT ?", [limit], Self.row)
    }

    public func entriesCount(since: Date) throws -> Int {
        try query("SELECT COUNT(*) FROM entry WHERE created_at>=?", [since]) { Int(sqlite3_column_int64($0, 0)) }.first ?? 0
    }

    // MARK: deletes to send

    public func pendingDeletes() throws -> [String] {
        try query("SELECT id FROM pending_delete", []) { String(cString: sqlite3_column_text($0, 0)) }
    }

    public func clearPendingDelete(_ id: String) throws {
        try run("DELETE FROM pending_delete WHERE id=?", [id])
    }

    // MARK: day counts (messages kept local, e.g. mostly Tanglish: counted, text never stored)

    public func count(day: String, kind: String) throws {
        try run("INSERT INTO capture_day(day,kind,count) VALUES(?,?,1) ON CONFLICT(day,kind) DO UPDATE SET count=count+1", [day, kind])
    }

    public func dayCount(day: String, kind: String) throws -> Int {
        try query("SELECT count FROM capture_day WHERE day=? AND kind=?", [day, kind]) { Int(sqlite3_column_int64($0, 0)) }.first ?? 0
    }

    // MARK: SQLite plumbing

    private static let cols = "id,text,app_id,app_name,device,created_at,word_count,english_score,hash,backspaces,tapped_words,duration_ms,capture_method,ready_at,synced_at"

    private static func row(_ s: OpaquePointer) -> Entry {
        func str(_ i: Int32) -> String { String(cString: sqlite3_column_text(s, i)) }
        func date(_ i: Int32) -> Date { Date(timeIntervalSince1970: sqlite3_column_double(s, i)) }
        func int(_ i: Int32) -> Int { Int(sqlite3_column_int64(s, i)) }
        return Entry(id: str(0), text: str(1), appId: str(2), appName: str(3), device: str(4), createdAt: date(5),
                     wordCount: int(6), englishScore: sqlite3_column_double(s, 7), hash: str(8), backspaces: int(9),
                     tappedWords: int(10), durationMs: int(11),
                     captureMethod: CaptureMethod(rawValue: str(12)) ?? .fieldRead, readyAt: date(13),
                     syncedAt: sqlite3_column_type(s, 14) == SQLITE_NULL ? nil : date(14))
    }

    private func exec(_ sql: String) throws {
        lock.lock(); defer { lock.unlock() }
        var err: UnsafeMutablePointer<CChar>?
        if sqlite3_exec(db, sql, nil, nil, &err) != SQLITE_OK {
            let msg = err.map { String(cString: $0) } ?? "sqlite error"
            sqlite3_free(err)
            throw StoreError(description: msg)
        }
    }

    private func changes() -> Int { Int(sqlite3_changes(db)) }

    private func transaction(_ body: () throws -> Void) throws {
        lock.lock(); defer { lock.unlock() }
        sqlite3_exec(db, "BEGIN", nil, nil, nil)
        do {
            try body()
            sqlite3_exec(db, "COMMIT", nil, nil, nil)
        } catch {
            sqlite3_exec(db, "ROLLBACK", nil, nil, nil)
            throw error
        }
    }

    private func run(_ sql: String, _ args: [Any?]) throws {
        _ = try query(sql, args) { _ in () }
    }

    private func query<T>(_ sql: String, _ args: [Any?], _ map: (OpaquePointer) -> T) throws -> [T] {
        lock.lock(); defer { lock.unlock() }
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else {
            throw StoreError(description: String(cString: sqlite3_errmsg(db)))
        }
        defer { sqlite3_finalize(s) }
        let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
        for (i, a) in args.enumerated() {
            let idx = Int32(i + 1)
            switch a {
            case nil: sqlite3_bind_null(s, idx)
            case let v as String: sqlite3_bind_text(s, idx, v, -1, transient)
            case let v as Int: sqlite3_bind_int64(s, idx, Int64(v))
            case let v as Double: sqlite3_bind_double(s, idx, v)
            case let v as Date: sqlite3_bind_double(s, idx, v.timeIntervalSince1970)
            default: throw StoreError(description: "unsupported bind \(String(describing: a))")
            }
        }
        var out: [T] = []
        while true {
            let rc = sqlite3_step(s)
            if rc == SQLITE_ROW { out.append(map(s)); continue }
            if rc == SQLITE_DONE { break }
            throw StoreError(description: String(cString: sqlite3_errmsg(db)))
        }
        return out
    }
}
