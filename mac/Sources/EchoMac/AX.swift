import AppKit
import ApplicationServices
import Carbon.HIToolbox
import EchoCore

/// Accessibility helpers. Every call here is a synchronous IPC into another app, so they only run on
/// the tracker's queue, never on the main thread or the event-tap thread.
enum AX {
    nonisolated(unsafe) static let systemWide: AXUIElement = {
        let e = AXUIElementCreateSystemWide()
        AXUIElementSetMessagingTimeout(e, 0.25)
        return e
    }()

    static func attr(_ el: AXUIElement, _ name: String) -> CFTypeRef? {
        var v: CFTypeRef?
        return AXUIElementCopyAttributeValue(el, name as CFString, &v) == .success ? v : nil
    }

    static func string(_ el: AXUIElement, _ name: String) -> String? { attr(el, name) as? String }

    static func element(_ el: AXUIElement, _ name: String) -> AXUIElement? {
        guard let v = attr(el, name), CFGetTypeID(v) == AXUIElementGetTypeID() else { return nil }
        return (v as! AXUIElement)
    }

    /// The focused element, asked of the system first and then of the frontmost app (Electron apps
    /// often only answer the second).
    static func focused(frontPid: pid_t?) -> AXUIElement? {
        if let el = element(systemWide, kAXFocusedUIElementAttribute) { return el }
        guard let pid = frontPid else { return nil }
        let app = AXUIElementCreateApplication(pid)
        AXUIElementSetMessagingTimeout(app, 0.25)
        return element(app, kAXFocusedUIElementAttribute)
    }

    static func pid(_ el: AXUIElement) -> pid_t? {
        var p: pid_t = 0
        return AXUIElementGetPid(el, &p) == .success ? p : nil
    }

    /// The field's text; nil if it has no readable string value.
    static func value(_ el: AXUIElement) -> String? {
        string(el, kAXValueAttribute)
    }

    static func info(_ el: AXUIElement) -> FieldInfo {
        var f = FieldInfo(role: string(el, kAXRoleAttribute), subrole: string(el, kAXSubroleAttribute),
                          identifier: string(el, kAXIdentifierAttribute), description: string(el, kAXDescriptionAttribute))
        var cur = element(el, kAXParentAttribute)
        var depth = 0
        while let c = cur, depth < 40 {
            switch string(c, kAXRoleAttribute) {
            case "AXWebArea": f.inWebArea = true
            case "AXToolbar": f.inToolbar = true
            case "AXWindow", "AXApplication": cur = nil; continue
            default: break
            }
            if f.inWebArea { break }
            cur = element(c, kAXParentAttribute)
            depth += 1
        }
        return f
    }

    /// Electron and Chromium only build their accessibility tree when asked.
    static func enableManualAccessibility(pid: pid_t) {
        let app = AXUIElementCreateApplication(pid)
        AXUIElementSetMessagingTimeout(app, 0.25)
        AXUIElementSetAttributeValue(app, "AXManualAccessibility" as CFString, kCFBooleanTrue)
    }

    static var secureInputOn: Bool { IsSecureEventInputEnabled() }
}

enum Permissions {
    static var accessibility: Bool { AXIsProcessTrusted() }
    static var inputMonitoring: Bool { CGPreflightListenEventAccess() }

    static func requestAccessibility() {
        let key = "AXTrustedCheckOptionPrompt"  // kAXTrustedCheckOptionPrompt
        _ = AXIsProcessTrustedWithOptions([key: true] as CFDictionary)
    }

    static func requestInputMonitoring() { _ = CGRequestListenEventAccess() }

    static func openSettings(_ pane: String) {
        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?\(pane)")!)
    }
}
