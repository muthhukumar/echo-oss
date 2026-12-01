import Foundation

/// Which apps may be captured. Defaults come from `capture-rules.json` (`mac.denyBundleIds`); the user
/// can deny more apps or undo a default. When in doubt, don't capture.
public struct AppPolicy: Sendable, Equatable {
    public var defaults: Set<String>
    /// Apps the user added to the denylist.
    public var denied: Set<String>
    /// Default-denied apps the user chose to allow.
    public var undenied: Set<String>

    public init(defaults: Set<String>, denied: Set<String> = [], undenied: Set<String> = []) {
        self.defaults = defaults
        self.denied = denied
        self.undenied = undenied
    }

    public func isDenied(_ bundleId: String?) -> Bool {
        // An app without a bundle id is a command-line tool or something odd: never capture.
        guard let id = bundleId, !id.isEmpty else { return true }
        if id == Self.ownBundleId { return true }
        if denied.contains(id) { return true }
        if defaults.contains(id) && !undenied.contains(id) { return true }
        return Self.keywordDenied(id)
    }

    /// Effective denylist (for the settings list).
    public var effective: [String] {
        (defaults.subtracting(undenied).union(denied)).sorted()
    }

    public mutating func setDenied(_ id: String, _ deny: Bool) {
        if deny {
            undenied.remove(id)
            if !defaults.contains(id) { denied.insert(id) }
        } else {
            denied.remove(id)
            if defaults.contains(id) { undenied.insert(id) }
        }
    }

    public static let ownBundleId = "com.muthukumar.echo.mac"

    /// Password managers, banking and terminals installed under ids the list doesn't know.
    static let denyKeywords = ["password", "1password", "keychain", "bitwarden", "lastpass", "dashlane",
                               "keepass", "authenticator", "bank", "wallet", "terminal", "iterm", "jetbrains"]

    static func keywordDenied(_ id: String) -> Bool {
        let l = id.lowercased()
        return denyKeywords.contains { l.contains($0) }
    }
}

/// What the Accessibility API tells us about the focused field.
public struct FieldInfo: Sendable, Equatable {
    public var role: String?
    public var subrole: String?
    /// True if an ancestor is an `AXWebArea` (the page, not the browser's own UI).
    public var inWebArea: Bool
    /// True if an ancestor is an `AXToolbar` (address bars, search fields in the window chrome).
    public var inToolbar: Bool
    public var identifier: String?
    public var description: String?

    public init(role: String?, subrole: String? = nil, inWebArea: Bool = false, inToolbar: Bool = false,
                identifier: String? = nil, description: String? = nil) {
        self.role = role
        self.subrole = subrole
        self.inWebArea = inWebArea
        self.inToolbar = inToolbar
        self.identifier = identifier
        self.description = description
    }
}

public enum FieldVerdict: String, Sendable, Equatable {
    case capture
    case secure          // password field, or macOS secure input is on
    case deniedApp
    case addressBar
    case notText         // a button, a list, a terminal view…
    case paused
}

/// The hard privacy rules for one field. Covered by tests.
public enum FieldPolicy {
    static let textRoles: Set<String> = ["AXTextField", "AXTextArea", "AXComboBox", "AXSearchField"]

    public static func decide(bundleId: String?, field: FieldInfo?, secureInput: Bool, apps: AppPolicy,
                              browsers: Set<String>, paused: Bool) -> FieldVerdict {
        if secureInput { return .secure }
        if let f = field, f.subrole == "AXSecureTextField" || f.role == "AXSecureTextField" { return .secure }
        if paused { return .paused }
        if apps.isDenied(bundleId) { return .deniedApp }
        guard let f = field else {
            // No AX element (some Electron and web fields): the keystroke buffer may still be used,
            // but never in a browser, where we can't tell the address bar from the page.
            return browsers.contains(bundleId ?? "") ? .addressBar : .capture
        }
        if browsers.contains(bundleId ?? "") && (!f.inWebArea || f.inToolbar) { return .addressBar }
        if f.inToolbar && f.role == "AXTextField" && looksLikeAddressBar(f) { return .addressBar }
        if f.subrole == "AXSearchField" || f.role == "AXSearchField" { return .notText }
        if let r = f.role, !textRoles.contains(r), !(f.inWebArea && r == "AXGroup") { return .notText }
        return .capture
    }

    static func looksLikeAddressBar(_ f: FieldInfo) -> Bool {
        let s = ((f.identifier ?? "") + " " + (f.description ?? "")).lowercased()
        return s.contains("address") || s.contains("url") || s.contains("location")
    }
}
