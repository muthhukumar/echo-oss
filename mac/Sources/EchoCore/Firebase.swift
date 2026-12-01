import CryptoKit
import Foundation
import Security

/// The values the Mac needs from `GoogleService-Info.plist` (the "Echo Mac" Apple app in Firebase).
public struct FirebaseConfig: Sendable {
    public let apiKey: String
    public let projectId: String
    public let bundleId: String
    /// The iOS-type OAuth client Firebase made for this app; used for Google sign-in with PKCE.
    public let clientId: String
    public let reversedClientId: String

    public init(apiKey: String, projectId: String, bundleId: String, clientId: String, reversedClientId: String) {
        self.apiKey = apiKey; self.projectId = projectId; self.bundleId = bundleId
        self.clientId = clientId; self.reversedClientId = reversedClientId
    }

    public init(plist url: URL) throws {
        let data = try Data(contentsOf: url)
        guard let d = try PropertyListSerialization.propertyList(from: data, format: nil) as? [String: Any],
              let key = d["API_KEY"] as? String, let project = d["PROJECT_ID"] as? String,
              let bundle = d["BUNDLE_ID"] as? String, let client = d["CLIENT_ID"] as? String,
              let reversed = d["REVERSED_CLIENT_ID"] as? String
        else { throw FirebaseError.config("GoogleService-Info.plist is missing a key") }
        self.init(apiKey: key, projectId: project, bundleId: bundle, clientId: client, reversedClientId: reversed)
    }

    public var redirectURI: String { "\(reversedClientId):/oauth2redirect" }
}

public enum FirebaseError: Error, CustomStringConvertible, Equatable {
    case config(String)
    case http(Int, String)
    case signedOut
    case bad(String)

    public var description: String {
        switch self {
        case .config(let s): return s
        case .http(let code, let body): return "HTTP \(code): \(body.prefix(300))"
        case .signedOut: return "Not signed in"
        case .bad(let s): return s
        }
    }
}

/// Firebase sign-in state. Stored in the Keychain by the app (only `refreshToken` really matters).
public struct AuthSession: Codable, Sendable, Equatable {
    public var uid: String
    public var email: String?
    public var idToken: String
    public var refreshToken: String
    public var expiresAt: Date

    public init(uid: String, email: String?, idToken: String, refreshToken: String, expiresAt: Date) {
        self.uid = uid; self.email = email; self.idToken = idToken; self.refreshToken = refreshToken; self.expiresAt = expiresAt
    }
}

/// Google sign-in (OAuth 2 authorization code + PKCE, the flow Google's own SDK uses on macOS) and
/// Firebase Auth over its REST API. The same Google account gets the same Firebase uid as Android.
public struct FirebaseAuthREST: Sendable {
    public let config: FirebaseConfig
    let http: HTTP

    public init(config: FirebaseConfig, session: URLSession = .shared) {
        self.config = config
        http = HTTP(session: session, bundleId: config.bundleId)
    }

    public struct PKCE: Sendable {
        public let verifier: String
        public let challenge: String
        public let state: String

        public init() {
            verifier = Self.random(48)
            challenge = Data(SHA256.hash(data: Data(verifier.utf8))).base64URL
            state = Self.random(16)
        }

        static func random(_ n: Int) -> String {
            var bytes = [UInt8](repeating: 0, count: n)
            _ = SecRandomCopyBytes(kSecRandomDefault, n, &bytes)
            return Data(bytes).base64URL
        }
    }

    public func authorizationURL(_ pkce: PKCE) -> URL {
        var c = URLComponents(string: "https://accounts.google.com/o/oauth2/v2/auth")!
        c.queryItems = [
            .init(name: "client_id", value: config.clientId),
            .init(name: "redirect_uri", value: config.redirectURI),
            .init(name: "response_type", value: "code"),
            .init(name: "scope", value: "openid email profile"),
            .init(name: "code_challenge", value: pkce.challenge),
            .init(name: "code_challenge_method", value: "S256"),
            .init(name: "state", value: pkce.state),
            .init(name: "prompt", value: "select_account"),
        ]
        return c.url!
    }

    /// The callback URL from the browser → a Firebase session.
    public func finishSignIn(callback: URL, pkce: PKCE) async throws -> AuthSession {
        let items = URLComponents(url: callback, resolvingAgainstBaseURL: false)?.queryItems ?? []
        func q(_ n: String) -> String? { items.first { $0.name == n }?.value }
        if let err = q("error") { throw FirebaseError.bad("Google sign-in: \(err)") }
        guard q("state") == pkce.state else { throw FirebaseError.bad("Google sign-in: state mismatch") }
        guard let code = q("code") else { throw FirebaseError.bad("Google sign-in: no code") }
        let token = try await http.form("https://oauth2.googleapis.com/token", [
            "client_id": config.clientId, "code": code, "code_verifier": pkce.verifier,
            "redirect_uri": config.redirectURI, "grant_type": "authorization_code",
        ])
        guard let idToken = token["id_token"] as? String else { throw FirebaseError.bad("Google sign-in: no id_token") }
        return try await signIn(googleIdToken: idToken)
    }

    public func signIn(googleIdToken: String) async throws -> AuthSession {
        let r = try await http.json("https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=\(config.apiKey)", [
            "postBody": "id_token=\(googleIdToken)&providerId=google.com",
            "requestUri": "http://localhost",
            "returnSecureToken": true,
            "returnIdpCredential": true,
        ])
        guard let uid = r["localId"] as? String, let id = r["idToken"] as? String, let refresh = r["refreshToken"] as? String
        else { throw FirebaseError.bad("Firebase sign-in: unexpected reply") }
        let expires = Double(r["expiresIn"] as? String ?? "3600") ?? 3600
        return AuthSession(uid: uid, email: r["email"] as? String, idToken: id, refreshToken: refresh,
                           expiresAt: Date().addingTimeInterval(expires))
    }

    public func refresh(_ s: AuthSession) async throws -> AuthSession {
        let r = try await http.form("https://securetoken.googleapis.com/v1/token?key=\(config.apiKey)", [
            "grant_type": "refresh_token", "refresh_token": s.refreshToken,
        ])
        guard let id = r["id_token"] as? String, let refresh = r["refresh_token"] as? String else {
            throw FirebaseError.bad("Firebase token refresh: unexpected reply")
        }
        let expires = Double(r["expires_in"] as? String ?? "3600") ?? 3600
        var n = s
        n.idToken = id
        n.refreshToken = refresh
        n.expiresAt = Date().addingTimeInterval(expires)
        return n
    }
}

/// Firestore over REST. Only `users/{uid}/entries` is written, with the same fields Android writes.
public struct FirestoreREST: Sendable {
    /// e.g. https://firestore.googleapis.com or http://127.0.0.1:8085 for the emulator.
    public let host: String
    public let projectId: String
    let http: HTTP

    public init(projectId: String, bundleId: String, host: String = "https://firestore.googleapis.com", session: URLSession = .shared) {
        self.host = host
        self.projectId = projectId
        http = HTTP(session: session, bundleId: bundleId)
    }

    var root: String { "\(host)/v1/projects/\(projectId)/databases/(default)/documents" }

    /// Creates `users/{uid}/entries/{id}` as `pending`, or does nothing if it exists: a retry after a
    /// lost reply must not reset an entry the server already corrected. True if it was created.
    @discardableResult
    public func createEntry(uid: String, _ e: Entry, token: String) async throws -> Bool {
        let url = "\(root)/users/\(uid)/entries?documentId=\(e.id)"
        let body = try JSONSerialization.data(withJSONObject: ["fields": Self.fields(e)])
        let (code, text) = try await http.send("POST", url, body: body, contentType: "application/json", token: token)
        if code == 409 { return false }                // ALREADY_EXISTS
        guard (200..<300).contains(code) else { throw FirebaseError.http(code, text) }
        return true
    }

    public func deleteEntry(uid: String, id: String, token: String) async throws {
        let (code, text) = try await http.send("DELETE", "\(root)/users/\(uid)/entries/\(id)", body: nil, contentType: nil, token: token)
        guard (200..<300).contains(code) || code == 404 else { throw FirebaseError.http(code, text) }
    }

    /// The raw document (tests and diagnostics).
    public func get(_ path: String, token: String) async throws -> [String: Any]? {
        let (code, text) = try await http.send("GET", "\(root)/\(path)", body: nil, contentType: nil, token: token)
        if code == 404 { return nil }
        guard (200..<300).contains(code) else { throw FirebaseError.http(code, text) }
        return try JSONSerialization.jsonObject(with: Data(text.utf8)) as? [String: Any]
    }

    public static func fields(_ e: Entry) -> [String: Any] {
        [
            "text": ["stringValue": e.text],
            "source": ["stringValue": "mac"],
            "appId": ["stringValue": e.appId],
            "appName": ["stringValue": e.appName],
            "device": ["stringValue": e.device],
            "createdAt": ["timestampValue": timestamp(e.createdAt)],
            "wordCount": ["integerValue": String(e.wordCount)],
            "englishScore": ["doubleValue": e.englishScore],
            "hash": ["stringValue": e.hash],
            "status": ["stringValue": "pending"],
            "typingStats": ["mapValue": ["fields": [
                "backspaces": ["integerValue": String(e.backspaces)],
                "swipedWords": ["integerValue": "0"],
                "tappedWords": ["integerValue": String(e.tappedWords)],
                "durationMs": ["integerValue": String(e.durationMs)],
            ]]],
            // The Mac has no autocorrect log.
            "autocorrections": ["arrayValue": [String: Any]()],
            "captureMethod": ["stringValue": e.captureMethod.rawValue],
        ]
    }

    static func timestamp(_ d: Date) -> String {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        f.timeZone = TimeZone(identifier: "UTC")
        return f.string(from: d)
    }
}

struct HTTP: Sendable {
    let session: URLSession
    let bundleId: String

    func send(_ method: String, _ url: String, body: Data?, contentType: String?, token: String?) async throws -> (Int, String) {
        guard let u = URL(string: url) else { throw FirebaseError.bad("bad URL \(url)") }
        var req = URLRequest(url: u, timeoutInterval: 30)
        req.httpMethod = method
        req.httpBody = body
        if let contentType { req.setValue(contentType, forHTTPHeaderField: "Content-Type") }
        if let token { req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        // The API key Firebase made for the Apple app only accepts calls naming its bundle id.
        req.setValue(bundleId, forHTTPHeaderField: "X-Ios-Bundle-Identifier")
        let (data, resp) = try await session.data(for: req)
        return ((resp as? HTTPURLResponse)?.statusCode ?? 0, String(decoding: data, as: UTF8.self))
    }

    func form(_ url: String, _ params: [String: String]) async throws -> [String: Any] {
        let unreserved = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
        func enc(_ s: String) -> String { s.addingPercentEncoding(withAllowedCharacters: unreserved) ?? s }
        let body = params.sorted { $0.key < $1.key }.map { "\(enc($0.key))=\(enc($0.value))" }.joined(separator: "&")
        let (code, text) = try await send("POST", url, body: Data(body.utf8), contentType: "application/x-www-form-urlencoded", token: nil)
        return try Self.object(code, text)
    }

    func json(_ url: String, _ obj: [String: Any]) async throws -> [String: Any] {
        let body = try JSONSerialization.data(withJSONObject: obj)
        let (code, text) = try await send("POST", url, body: body, contentType: "application/json", token: nil)
        return try Self.object(code, text)
    }

    static func object(_ code: Int, _ text: String) throws -> [String: Any] {
        guard (200..<300).contains(code) else { throw FirebaseError.http(code, text) }
        guard let o = try JSONSerialization.jsonObject(with: Data(text.utf8)) as? [String: Any] else {
            throw FirebaseError.bad("not a JSON object")
        }
        return o
    }
}

extension Data {
    var base64URL: String {
        base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }
}
