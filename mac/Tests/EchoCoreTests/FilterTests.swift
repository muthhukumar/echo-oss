import CryptoKit
import Foundation
import Testing
@testable import EchoCore

struct Fixture: Decodable, Sendable, CustomTestStringConvertible {
    let text: String
    let expect: String
    let reason: String?
    var testDescription: String { "\(expect): \"\(text.prefix(40))\"" }
}

struct Fixtures: Decodable { let cases: [Fixture] }

let fixtures = try! JSONDecoder().decode(Fixtures.self, from: Data(contentsOf: Repo.shared("capture-fixtures.json"))).cases

@Suite struct FilterTests {
    let filter = Repo.filter()

    @Test("shared fixtures (same file as Android)", arguments: fixtures)
    func fixture(_ f: Fixture) {
        let v = filter.check(f.text)
        #expect(v.kind.rawValue == f.expect)
        #expect(v.reason == f.reason)
    }

    @Test func fixturesCoverEveryRule() {
        let reasons = Set(fixtures.compactMap(\.reason))
        #expect(reasons.isSuperset(of: ["empty", "url", "email", "numbers", "otp", "code", "too-short", "not-english"]))
    }

    @Test func trimsAndCounts() {
        let v = filter.check("  Hey, are you coming to the office today?  ")
        #expect(v.text == "Hey, are you coming to the office today?")
        #expect(v.wordCount == 8)
        #expect(v.englishScore == 1)
    }

    @Test func minWordsSetting() {
        #expect(Repo.filter(minWords: 2).check("on my way").kind == .upload)
    }

    @Test func possessivesCountAsEnglish() {
        #expect(filter.check("I will meet Ravi's teams' managers tomorrow").kind == .upload)
    }

    @Test func hashCollapsesWhitespaceLikeAndroid() {
        let expected = SHA256.hash(data: Data("hello there world".utf8)).map { String(format: "%02x", $0) }.joined()
        #expect(EntryFilter.hash("  hello \t there\n\nworld ") == expected)
    }
}
