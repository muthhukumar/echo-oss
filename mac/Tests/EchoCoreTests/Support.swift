import Foundation
@testable import EchoCore

/// Repo paths, so the tests read the same `shared/` files Android's tests read.
enum Repo {
    static let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    static func shared(_ name: String) -> URL { root.appendingPathComponent("shared").appendingPathComponent(name) }

    static let rules: CaptureRules = try! CaptureRules.parse(Data(contentsOf: shared("capture-rules.json")))
    static let words = WordList(text: try! String(contentsOf: shared("wordlist/en_words.txt"), encoding: .utf8))
    static func filter(minWords: Int? = nil) -> EntryFilter { try! EntryFilter(rules: rules, wordList: words, minWords: minWords) }

    static var policy: AppPolicy { AppPolicy(defaults: Set(rules.mac.denyBundleIds)) }
    static var browsers: Set<String> { Set(rules.mac.browserBundleIds) }
}

final class TestClock: @unchecked Sendable {
    var now = Date(timeIntervalSince1970: 1_800_000_000)
    func advance(_ s: TimeInterval) { now = now.addingTimeInterval(s) }
}
