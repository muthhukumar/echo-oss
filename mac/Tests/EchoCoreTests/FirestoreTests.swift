import Foundation
import Testing
@testable import EchoCore

@Suite struct FirestoreTests {
    let entry = Entry(id: "e1", text: "I will send the report by tomorrow evening", appId: "com.tinyspeck.slackmacgap",
                      appName: "Slack", device: "Muthu's Mac", createdAt: Date(timeIntervalSince1970: 1_800_000_000.5),
                      wordCount: 8, englishScore: 1, hash: "h", backspaces: 3, tappedWords: 8, durationMs: 4200,
                      captureMethod: .reconstructed, readyAt: Date())

    @Test func fieldsMatchTheAndroidShape() throws {
        let f = FirestoreREST.fields(entry)
        #expect(Set(f.keys) == ["text", "source", "appId", "appName", "device", "createdAt", "wordCount", "englishScore",
                                "hash", "status", "typingStats", "autocorrections", "captureMethod"])
        #expect((f["source"] as? [String: String])?["stringValue"] == "mac")
        #expect((f["status"] as? [String: String])?["stringValue"] == "pending")
        #expect((f["captureMethod"] as? [String: String])?["stringValue"] == "reconstructed")
        #expect((f["createdAt"] as? [String: String])?["timestampValue"] == "2027-01-15T08:00:00.500Z")
        #expect((f["wordCount"] as? [String: String])?["integerValue"] == "8")
        _ = try JSONSerialization.data(withJSONObject: ["fields": f])
    }

    @Test func authorizationURLUsesPKCE() {
        let auth = FirebaseAuthREST(config: FirebaseConfig(apiKey: "k", projectId: "p", bundleId: "b",
                                                           clientId: "123-abc.apps.googleusercontent.com",
                                                           reversedClientId: "com.googleusercontent.apps.123-abc"))
        let pkce = FirebaseAuthREST.PKCE()
        let q = URLComponents(url: auth.authorizationURL(pkce), resolvingAgainstBaseURL: false)!.queryItems!
        func v(_ n: String) -> String? { q.first { $0.name == n }?.value }
        #expect(v("redirect_uri") == "com.googleusercontent.apps.123-abc:/oauth2redirect")
        #expect(v("code_challenge_method") == "S256")
        #expect(v("code_challenge")?.count == 43)
        #expect(pkce.verifier.count >= 43)
    }

    /// Runs against the Firestore emulator when `FIRESTORE_EMULATOR_HOST` is set
    /// (`firebase emulators:start --only firestore`). The emulator accepts the token "owner".
    @Test(.enabled(if: ProcessInfo.processInfo.environment["FIRESTORE_EMULATOR_HOST"] != nil))
    func createIfMissingAgainstTheEmulator() async throws {
        let host = ProcessInfo.processInfo.environment["FIRESTORE_EMULATOR_HOST"]!
        let env = ProcessInfo.processInfo.environment
        let fs = FirestoreREST(projectId: env["GCLOUD_PROJECT"] ?? "demo-echo", bundleId: "com.muthukumar.echo.mac", host: "http://\(host)")
        let uid = "mac-test-\(UUID().uuidString.prefix(8))"
        var e = entry
        e.id = UUID().uuidString.lowercased()
        #expect(try await fs.createEntry(uid: uid, e, token: "owner"))
        #expect(try await !fs.createEntry(uid: uid, e, token: "owner"))     // retry: left alone
        let doc = try #require(try await fs.get("users/\(uid)/entries/\(e.id)", token: "owner"))
        let fields = try #require(doc["fields"] as? [String: Any])
        #expect((fields["text"] as? [String: Any])?["stringValue"] as? String == e.text)
        #expect((fields["status"] as? [String: Any])?["stringValue"] as? String == "pending")
        try await fs.deleteEntry(uid: uid, id: e.id, token: "owner")
        #expect(try await fs.get("users/\(uid)/entries/\(e.id)", token: "owner") == nil)
        try await fs.deleteEntry(uid: uid, id: e.id, token: "owner")        // already gone: fine
    }
}
