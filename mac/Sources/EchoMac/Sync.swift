import AppKit
import AuthenticationServices
import EchoCore
import Foundation
import Security

/// The Firebase session in the login Keychain. Signed with the stable "Local Code Signing" identity,
/// so the item stays readable across rebuilds without prompts.
enum Keychain {
    static let service = "com.muthukumar.echo.mac"
    static let account = "firebase-session"

    static func load() -> AuthSession? {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                kSecAttrAccount as String: account, kSecReturnData as String: true]
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return try? JSONDecoder().decode(AuthSession.self, from: data)
    }

    static func save(_ s: AuthSession) {
        guard let data = try? JSONEncoder().encode(s) else { return }
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                kSecAttrAccount as String: account]
        if SecItemUpdate(q as CFDictionary, [kSecValueData as String: data] as CFDictionary) == errSecItemNotFound {
            var add = q
            add[kSecValueData as String] = data
            add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
            SecItemAdd(add as CFDictionary, nil)
        }
    }

    static func clear() {
        SecItemDelete([kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                       kSecAttrAccount as String: account] as CFDictionary)
    }
}

/// Uploads ready entries to `users/{uid}/entries/{id}` and sends deletes. Works offline: anything that
/// fails stays queued for the next run (every minute, after a capture, or on "Sync now").
actor SyncService {
    struct Status: Sendable, Equatable {
        var email: String?
        var lastSync: Date?
        var error: String?
        var queued = 0
        var running = false
    }

    let store: EntryStore
    let auth: FirebaseAuthREST?
    let firestore: FirestoreREST?
    private var session: AuthSession?
    private(set) var status = Status()
    private var onStatus: @Sendable (Status) -> Void = { _ in }

    init(store: EntryStore, config: FirebaseConfig?) {
        self.store = store
        auth = config.map { FirebaseAuthREST(config: $0) }
        firestore = config.map { FirestoreREST(projectId: $0.projectId, bundleId: $0.bundleId) }
        session = Keychain.load()
        status.email = session?.email
    }

    func observe(_ f: @escaping @Sendable (Status) -> Void) {
        onStatus = f
        publish()
    }

    var signedIn: Bool { session != nil }

    func signedIn(_ s: AuthSession) {
        session = s
        Keychain.save(s)
        status.email = s.email
        status.error = nil
        publish()
    }

    func signOut() {
        session = nil
        Keychain.clear()
        status.email = nil
        status.lastSync = nil
        publish()
    }

    private func publish() {
        status.queued = (try? store.unsyncedCount()) ?? 0
        onStatus(status)
    }

    func run() async {
        guard !status.running else { return }
        status.running = true
        defer { status.running = false; publish() }
        guard let firestore, var s = session else { publish(); return }
        do {
            if s.expiresAt.timeIntervalSinceNow < 300, let auth {
                s = try await auth.refresh(s)
                session = s
                Keychain.save(s)
            }
            for id in try store.pendingDeletes() {
                try await firestore.deleteEntry(uid: s.uid, id: id, token: s.idToken)
                try store.clearPendingDelete(id)
            }
            while true {
                let batch = try store.unsynced(readyBy: Date(), limit: 50)
                if batch.isEmpty { break }
                for e in batch {
                    try await firestore.createEntry(uid: s.uid, e, token: s.idToken)
                    try store.markSynced(e.id, at: Date())
                }
            }
            status.lastSync = Date()
            status.error = nil
        } catch let e as FirebaseError {
            if case .http(let code, let body) = e, code == 400, body.contains("TOKEN") || body.contains("INVALID_REFRESH") {
                // The refresh token was revoked: sign in again.
                signOut()
                status.error = "Signed out by Google. Sign in again."
            } else {
                if case .http(401, _) = e { session?.expiresAt = .distantPast }   // refresh on the next run
                status.error = e.description
            }
        } catch {
            status.error = (error as NSError).localizedDescription
        }
    }
}

/// Google sign-in in the system web sheet, redirected back to the app's reversed-client-id URL scheme.
@MainActor
final class GoogleSignIn: NSObject, ASWebAuthenticationPresentationContextProviding {
    private var current: ASWebAuthenticationSession?
    private var anchor: NSWindow?

    func signIn(auth: FirebaseAuthREST, from window: NSWindow?) async throws -> AuthSession {
        let pkce = FirebaseAuthREST.PKCE()
        anchor = window
        let callback: URL = try await withCheckedThrowingContinuation { cont in
            let s = ASWebAuthenticationSession(url: auth.authorizationURL(pkce), callbackURLScheme: auth.config.reversedClientId) { url, error in
                if let url { cont.resume(returning: url) } else { cont.resume(throwing: error ?? FirebaseError.bad("Sign-in cancelled")) }
            }
            s.presentationContextProvider = self
            current = s
            if !s.start() { cont.resume(throwing: FirebaseError.bad("Couldn't open the sign-in sheet")) }
        }
        current = nil
        return try await auth.finishSignIn(callback: callback, pkce: pkce)
    }

    nonisolated func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        MainActor.assumeIsolated { anchor ?? NSApp.windows.first { $0.isVisible } ?? NSWindow() }
    }
}
