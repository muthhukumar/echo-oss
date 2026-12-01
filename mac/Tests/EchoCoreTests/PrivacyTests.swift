import Testing
@testable import EchoCore

/// Hard privacy rules: secure fields, secure input, denylisted apps and address bars are never captured.
@Suite struct PrivacyTests {
    let text = FieldInfo(role: "AXTextArea")

    func decide(_ id: String?, _ f: FieldInfo?, secure: Bool = false, apps: AppPolicy = Repo.policy, paused: Bool = false) -> FieldVerdict {
        FieldPolicy.decide(bundleId: id, field: f, secureInput: secure, apps: apps, browsers: Repo.browsers, paused: paused)
    }

    @Test func secureTextFieldNeverCaptured() {
        #expect(decide("com.tinyspeck.slackmacgap", FieldInfo(role: "AXTextField", subrole: "AXSecureTextField")) == .secure)
        #expect(decide("com.google.Chrome", FieldInfo(role: "AXTextField", subrole: "AXSecureTextField", inWebArea: true)) == .secure)
    }

    @Test func secureInputNeverCaptured() {
        #expect(decide("com.tinyspeck.slackmacgap", text, secure: true) == .secure)
        #expect(decide("com.tinyspeck.slackmacgap", nil, secure: true) == .secure)
    }

    @Test("default denylist", arguments: [
        "com.1password.1password", "com.apple.keychainaccess", "com.apple.Passwords", "com.apple.Terminal",
        "com.googlecode.iterm2", "com.apple.dt.Xcode", "com.microsoft.VSCode", "com.jetbrains.intellij",
        "com.jetbrains.pycharm", "com.bitwarden.desktop",
    ])
    func defaultDenied(_ id: String) {
        #expect(decide(id, text) == .deniedApp)
    }

    @Test func keywordDeniesUnknownPasswordManagersAndBanks() {
        #expect(decide("com.example.SuperPasswordVault", text) == .deniedApp)
        #expect(decide("com.hdfcbank.mac", text) == .deniedApp)
        #expect(decide("com.jetbrains.rider", text) == .deniedApp)
    }

    @Test func ownAppAndUnknownAppsNeverCaptured() {
        #expect(decide(AppPolicy.ownBundleId, text) == .deniedApp)
        #expect(decide(nil, text) == .deniedApp)
        #expect(decide("", text) == .deniedApp)
    }

    @Test func userEditsTheDenylist() {
        var p = Repo.policy
        p.setDenied("com.tinyspeck.slackmacgap", true)
        #expect(decide("com.tinyspeck.slackmacgap", text, apps: p) == .deniedApp)
        p.setDenied("com.tinyspeck.slackmacgap", false)
        #expect(decide("com.tinyspeck.slackmacgap", text, apps: p) == .capture)
        p.setDenied("com.apple.dt.Xcode", false)
        #expect(decide("com.apple.dt.Xcode", text, apps: p) == .capture)
        #expect(!p.effective.contains("com.apple.dt.Xcode"))
        p.setDenied("com.apple.dt.Xcode", true)
        #expect(decide("com.apple.dt.Xcode", text, apps: p) == .deniedApp)
    }

    @Test func keywordDenialCantBeUndone() {
        var p = Repo.policy
        p.setDenied("com.example.passwords", false)
        #expect(decide("com.example.passwords", text, apps: p) == .deniedApp)
    }

    @Test func browserAddressBarSkipped() {
        // Chrome's omnibox and Safari's address field live in the window toolbar, outside the page.
        #expect(decide("com.google.Chrome", FieldInfo(role: "AXTextField", inToolbar: true, description: "Address and search bar")) == .addressBar)
        #expect(decide("com.apple.Safari", FieldInfo(role: "AXTextField", inToolbar: true, identifier: "WEB_BROWSER_ADDRESS_AND_SEARCH_FIELD")) == .addressBar)
        #expect(decide("com.google.Chrome", FieldInfo(role: "AXTextField")) == .addressBar)
        // No AX element in a browser: we can't tell the address bar from the page.
        #expect(decide("com.google.Chrome", nil) == .addressBar)
    }

    @Test func browserPageFieldCaptured() {
        #expect(decide("com.google.Chrome", FieldInfo(role: "AXTextArea", inWebArea: true)) == .capture)
        #expect(decide("com.apple.Safari", FieldInfo(role: "AXGroup", inWebArea: true)) == .capture)   // contenteditable
    }

    @Test func addressBarOutsideBrowsers() {
        #expect(decide("com.example.app", FieldInfo(role: "AXTextField", inToolbar: true, description: "URL")) == .addressBar)
    }

    @Test func nonTextAndSearchFieldsSkipped() {
        #expect(decide("com.tinyspeck.slackmacgap", FieldInfo(role: "AXButton")) == .notText)
        #expect(decide("com.apple.finder", FieldInfo(role: "AXTextField", subrole: "AXSearchField")) == .notText)
    }

    @Test func chatFieldsCaptured() {
        #expect(decide("com.tinyspeck.slackmacgap", FieldInfo(role: "AXTextArea", inWebArea: true)) == .capture)
        #expect(decide("com.microsoft.teams2", FieldInfo(role: "AXTextArea", inWebArea: true)) == .capture)
        #expect(decide("net.whatsapp.WhatsApp", FieldInfo(role: "AXTextArea")) == .capture)
        #expect(decide("com.tinyspeck.slackmacgap", nil) == .capture)  // Electron without AX: keystroke buffer
    }

    @Test func pauseStopsCapture() {
        #expect(decide("com.tinyspeck.slackmacgap", text, paused: true) == .paused)
        // A secure field still reports secure (the stronger reason) while paused.
        #expect(decide("x.y", FieldInfo(role: "AXTextField", subrole: "AXSecureTextField"), paused: true) == .secure)
    }
}
