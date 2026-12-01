import AppKit
import EchoCore
import SwiftUI

@main
struct EchoApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) var delegate

    var body: some Scene {
        MenuBarExtra {
            MenuContent()
                .environmentObject(delegate.model)
        } label: {
            MenuBarIcon().environmentObject(delegate.model)
        }
        .menuBarExtraStyle(.window)
    }
}

@MainActor
final class AppDelegate: NSObject, NSApplicationDelegate {
    let model = AppModel()

    func applicationDidFinishLaunching(_ n: Notification) {
        NSApp.setActivationPolicy(.accessory)
        Windows.shared.model = model
        if !model.settings.onboarded || !model.permissionsOK {
            Windows.shared.show(.onboarding)
        }
    }
}

struct MenuBarIcon: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        let name: String
        if !model.permissionsOK || !model.trackerRunning { name = "exclamationmark.bubble" }
        else if model.paused { name = "pause.circle" }
        else { name = "text.bubble" }
        return Image(systemName: name)
    }
}

/// Settings and onboarding live in ordinary windows (the app has no Dock icon), brought to the front
/// on the current space.
@MainActor
final class Windows {
    static let shared = Windows()
    enum Kind { case onboarding, settings }

    var model: AppModel!
    private var windows: [Kind: NSWindow] = [:]

    func show(_ kind: Kind) {
        if let w = windows[kind] {
            NSApp.activate()
            w.makeKeyAndOrderFront(nil)
            return
        }
        let view: AnyView
        let title: String
        let size: NSSize
        switch kind {
        case .onboarding:
            view = AnyView(OnboardingView().environmentObject(model))
            title = "Welcome to Echo"
            size = NSSize(width: 520, height: 600)
        case .settings:
            view = AnyView(SettingsView().environmentObject(model))
            title = "Echo Settings"
            size = NSSize(width: 620, height: 560)
        }
        let w = NSWindow(contentRect: NSRect(origin: .zero, size: size), styleMask: [.titled, .closable, .miniaturizable, .resizable],
                         backing: .buffered, defer: false)
        w.title = title
        w.isReleasedWhenClosed = false
        w.contentView = NSHostingView(rootView: view)
        w.setContentSize(size)
        w.contentMinSize = NSSize(width: 460, height: 420)
        w.center()
        w.collectionBehavior = [.moveToActiveSpace]
        windows[kind] = w
        NSApp.activate()
        w.makeKeyAndOrderFront(nil)
    }

    func window(_ kind: Kind) -> NSWindow? { windows[kind] }

    func close(_ kind: Kind) { windows[kind]?.close() }
}

/// Margin: deep navy / warm paper, crimson red-pen accent, serif for your sentences.
enum Margin {
    static func dyn(_ light: UInt32, _ dark: UInt32) -> Color {
        Color(nsColor: NSColor(name: nil) { a in
            let v = a.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua ? dark : light
            return NSColor(srgbRed: CGFloat((v >> 16) & 0xFF) / 255, green: CGFloat((v >> 8) & 0xFF) / 255,
                           blue: CGFloat(v & 0xFF) / 255, alpha: 1)
        })
    }

    static let accent = dyn(0xB42535, 0xE0505B)
    static let ink = dyn(0x1B2030, 0xECE8DF)
    static let ink2 = dyn(0x4D5163, 0xB4B3AD)
    static let ink3 = dyn(0x7F8291, 0x7E8292)
    static let surface = dyn(0xFFFDF8, 0x161C2A)
    static let surface2 = dyn(0xECE7DC, 0x1E2536)
    static let good = dyn(0x2E8360, 0x7FCBA5)
    static let amber = dyn(0xB57A12, 0xE2B66B)

    static func sentence(_ size: CGFloat = 13) -> Font { .system(size: size, design: .serif) }
}
