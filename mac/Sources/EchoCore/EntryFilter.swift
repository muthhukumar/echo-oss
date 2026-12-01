import CryptoKit
import Foundation

/// `shared/capture-rules.json`: the filters and default denylists the phone and the Mac share.
public struct CaptureRules: Decodable, Sendable {
    public let version: Int
    public let minWords: Int
    public let englishRatio: Double
    public let dedupeMinutes: Int
    public let maxChars: Int
    public let wordPattern: String
    public let skipPatterns: [String: String]
    public let codeSymbolRatio: Double
    public let codeSymbols: String
    public let mac: MacRules

    public struct MacRules: Decodable, Sendable {
        public let denyBundleIds: [String]
        public let browserBundleIds: [String]
    }

    public static func parse(_ data: Data) throws -> CaptureRules {
        try JSONDecoder().decode(CaptureRules.self, from: data)
    }

    /// Order the skip rules are tried in; the same as the JSON file (and Android's map order).
    static let skipOrder = ["url", "email", "numbers", "otp"]
}

/// The English word list (`shared/wordlist/en_words.txt`, lowercase, one per line).
public struct WordList: Sendable {
    private let words: Set<String>

    public init(text: String) {
        var set = Set<String>(minimumCapacity: 160_000)
        text.enumerateLines { line, _ in
            if !line.isEmpty { set.insert(line) }
        }
        words = set
    }

    public init(words: Set<String>) { self.words = words }

    public func contains(_ w: String) -> Bool { words.contains(w) }
    public var count: Int { words.count }
}

/// Decides what happens to a captured message before anything is uploaded: `.upload` (sent for
/// correction), `.local` (counted here, never uploaded, e.g. mostly Tanglish) or `.skip` (not saved:
/// too short, a URL, an OTP, code…). A port of Android's `EntryFilter`; both run
/// `shared/capture-fixtures.json` in their tests.
public struct EntryFilter: Sendable {
    public enum Kind: String, Sendable { case upload, local, skip }

    public struct Verdict: Sendable, Equatable {
        public let kind: Kind
        /// Nil for uploads; otherwise the rule, matching the names in the shared fixtures.
        public let reason: String?
        /// Trimmed, at most `maxChars` long.
        public let text: String
        public let wordCount: Int
        /// Share of words (with letters) found in the English dictionary, 0–1.
        public let englishScore: Double
    }

    public let rules: CaptureRules
    public let minWords: Int
    public let englishRatio: Double
    private let wordList: WordList
    private let word: NSRegularExpression
    private let skips: [(String, NSRegularExpression)]
    private let symbols: Set<Character>

    public init(rules: CaptureRules, wordList: WordList, minWords: Int? = nil, englishRatio: Double? = nil) throws {
        self.rules = rules
        self.wordList = wordList
        self.minWords = minWords ?? rules.minWords
        self.englishRatio = englishRatio ?? rules.englishRatio
        word = try NSRegularExpression(pattern: rules.wordPattern)
        let names = CaptureRules.skipOrder.filter { rules.skipPatterns[$0] != nil }
            + rules.skipPatterns.keys.filter { !CaptureRules.skipOrder.contains($0) }.sorted()
        skips = try names.map { ($0, try NSRegularExpression(pattern: rules.skipPatterns[$0]!)) }
        symbols = Set(rules.codeSymbols)
    }

    public func check(_ raw: String) -> Verdict {
        let text = String(raw.trimmingCharacters(in: .whitespacesAndNewlines).prefix(rules.maxChars))
        let ns = text as NSString
        let words = word.matches(in: text, range: NSRange(location: 0, length: ns.length)).map { ns.substring(with: $0.range) }
        let lettered = words.filter { $0.contains(where: \.isLetter) }
        let english = lettered.filter(isEnglish).count
        let score = lettered.isEmpty ? 0 : Double(english) / Double(lettered.count)
        func v(_ kind: Kind, _ reason: String?) -> Verdict {
            Verdict(kind: kind, reason: reason, text: text, wordCount: words.count, englishScore: score)
        }

        if text.isEmpty { return v(.skip, "empty") }
        for (name, re) in skips where Self.fullMatch(re, text) { return v(.skip, name) }
        let visible = text.filter { !$0.isWhitespace }.count
        if visible > 0, Double(text.filter { symbols.contains($0) }.count) / Double(visible) >= rules.codeSymbolRatio {
            return v(.skip, "code")
        }
        if words.count < minWords { return v(.skip, "too-short") }
        if score < englishRatio { return v(.local, "not-english") }
        return v(.upload, nil)
    }

    private static func fullMatch(_ re: NSRegularExpression, _ s: String) -> Bool {
        let len = (s as NSString).length
        guard let m = re.firstMatch(in: s, options: [.anchored], range: NSRange(location: 0, length: len)) else { return false }
        return m.range.location == 0 && m.range.length == len
    }

    private func isEnglish(_ w: String) -> Bool {
        let n = w.replacingOccurrences(of: "’", with: "'").trimmingCharacters(in: CharacterSet(charactersIn: "'-"))
        if n.isEmpty { return false }
        if wordList.contains(n) || wordList.contains(n.lowercased()) { return true }
        // Possessives and contractions the list may not hold: "Ravi's", "teams'".
        var stem = n
        if stem.hasSuffix("'s") { stem.removeLast(2) }
        if stem.hasSuffix("'") { stem.removeLast() }
        return stem != n && !stem.isEmpty && (wordList.contains(stem) || wordList.contains(stem.lowercased()))
    }

    /// Dedupe key: SHA-256 of the trimmed text with whitespace collapsed (same as Android).
    public static func hash(_ text: String) -> String {
        let norm = text.trimmingCharacters(in: .whitespacesAndNewlines)
            // Java's `\s` (Android) is ASCII whitespace only; ICU's is Unicode, so spell it out.
            .replacingOccurrences(of: "[ \\t\\n\\u000B\\f\\r]+", with: " ", options: .regularExpression)
        return SHA256.hash(data: Data(norm.utf8)).map { String(format: "%02x", $0) }.joined()
    }
}
