import AppKit
import EchoCore
import ServiceManagement
import SwiftUI

// MARK: menu-bar panel

struct MenuContent: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            header
            Divider().padding(.vertical, 8)
            today
            Divider().padding(.vertical, 8)
            pauseControls
            Divider().padding(.vertical, 8)
            recentList
            Divider().padding(.vertical, 8)
            footer
        }
        .padding(14)
        .frame(width: 340)
        .tint(Margin.accent)
        .onAppear { model.refresh() }
    }

    var status: (String, Color, String) {
        if !model.inputMonitoring || !model.accessibility { return ("Needs permission", Margin.amber, "exclamationmark.triangle.fill") }
        if !model.trackerRunning { return ("Not running", Margin.amber, "exclamationmark.triangle.fill") }
        if model.paused {
            if case .until(let d) = model.settings.pause {
                return ("Paused until \(d.formatted(date: Calendar.current.isDateInToday(d) ? .omitted : .abbreviated, time: .shortened))", Margin.ink3, "pause.circle.fill")
            }
            return ("Paused", Margin.ink3, "pause.circle.fill")
        }
        if case .blocked(let v, let app) = model.field {
            let why: String
            switch v {
            case .secure: why = "password field"
            case .deniedApp: why = app
            case .addressBar: why = "address bar"
            case .notText: why = "not a text field"
            case .paused: why = "paused"
            case .capture: why = ""
            }
            return ("Not here · \(why)", Margin.ink3, "eye.slash")
        }
        return ("Capturing", Margin.accent, "record.circle")
    }

    var header: some View {
        HStack(spacing: 8) {
            Text("Echo").font(.system(size: 15, weight: .semibold))
            Spacer()
            let (text, color, icon) = status
            Label(text, systemImage: icon)
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(color)
                .lineLimit(1)
        }
    }

    var today: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text("\(model.todayCaptured)").font(.system(size: 22, weight: .semibold)).monospacedDigit()
                Text(model.todayCaptured == 1 ? "message today" : "messages today").foregroundStyle(Margin.ink2)
                Spacer()
                if model.todayLocal > 0 {
                    Text("\(model.todayLocal) kept local").font(.caption).foregroundStyle(Margin.ink3)
                        .help("Mostly not English: counted here, never uploaded")
                }
            }
            syncLine
            if !model.permissionsOK {
                Button("Grant permissions…") { Windows.shared.show(.onboarding) }
            }
        }
    }

    @ViewBuilder var syncLine: some View {
        let s = model.sync
        HStack(spacing: 4) {
            if !model.signedIn {
                Image(systemName: "icloud.slash")
                Text(s.error ?? "Not signed in. Entries stay on this Mac.")
            } else if let err = s.error {
                Image(systemName: "exclamationmark.icloud")
                Text(err).lineLimit(2)
            } else if s.queued > 0 {
                Image(systemName: "arrow.triangle.2.circlepath.icloud")
                Text("\(s.queued) waiting to sync")
            } else {
                Image(systemName: "checkmark.icloud")
                Text(s.lastSync.map { "Synced \($0.formatted(.relative(presentation: .named)))" } ?? "Synced")
            }
        }
        .font(.caption)
        .foregroundStyle(Margin.ink3)
    }

    var pauseControls: some View {
        HStack(spacing: 6) {
            if model.paused {
                Button { model.pause(.none) } label: { Label("Resume", systemImage: "play.fill") }
                    .buttonStyle(.borderedProminent)
            } else {
                Text("Pause").foregroundStyle(Margin.ink2)
                Spacer()
                Button("1 hour") { model.pause(.oneHour(from: Date())) }
                Button("Until tomorrow") { model.pause(.untilTomorrow(from: Date())) }
                Button("Until resumed") { model.pause(.indefinitely) }
            }
        }
        .controlSize(.small)
    }

    var recentList: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Recent").font(.caption.weight(.semibold)).foregroundStyle(Margin.ink3).textCase(.uppercase)
            if model.recent.isEmpty {
                Text("Nothing captured yet. Send a message in Slack, Teams or a browser.")
                    .font(.callout).foregroundStyle(Margin.ink3).padding(.vertical, 6)
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 2) {
                        ForEach(model.recent) { RecentRow(entry: $0) }
                    }
                }
                .frame(maxHeight: 300)
            }
        }
    }

    var footer: some View {
        VStack(alignment: .leading, spacing: 6) {
            if model.runnerInstalled {
                HStack {
                    Button { model.correctNow() } label: {
                        Label(model.runnerRunning ? "Correcting…" : "Correct now", systemImage: "wand.and.stars")
                    }
                    .disabled(model.runnerRunning)
                    if model.runnerRunning { ProgressView().controlSize(.small) }
                }
                if let out = model.runnerOutput {
                    Text(out).font(.system(size: 10, design: .monospaced)).foregroundStyle(Margin.ink3).lineLimit(4)
                        .textSelection(.enabled)
                }
            }
            HStack {
                Button("Settings…") { Windows.shared.show(.settings) }
                Spacer()
                Button("Quit Echo") { NSApp.terminate(nil) }
            }
        }
        .buttonStyle(.borderless)
    }
}

struct RecentRow: View {
    @EnvironmentObject var model: AppModel
    let entry: Entry
    @State private var hover = false

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 4) {
                    Text(entry.appName).font(.caption.weight(.medium)).foregroundStyle(Margin.ink2)
                    Text(entry.createdAt.formatted(date: .omitted, time: .shortened)).font(.caption).foregroundStyle(Margin.ink3)
                    if entry.syncedAt == nil {
                        Image(systemName: "clock").font(.system(size: 9)).foregroundStyle(Margin.ink3).help("Not synced yet")
                    }
                    if entry.captureMethod == .reconstructed {
                        Image(systemName: "keyboard").font(.system(size: 9)).foregroundStyle(Margin.ink3)
                            .help("Rebuilt from keystrokes (the field couldn't be read)")
                    }
                }
                Text(entry.text).font(Margin.sentence()).foregroundStyle(Margin.ink).lineLimit(2)
            }
            Spacer(minLength: 0)
            Button { model.delete(entry) } label: { Image(systemName: "trash") }
                .buttonStyle(.borderless)
                .foregroundStyle(Margin.ink3)
                .opacity(hover ? 1 : 0)
                .help("Delete (also from Firestore)")
        }
        .padding(.vertical, 5)
        .padding(.horizontal, 6)
        .background(RoundedRectangle(cornerRadius: 6).fill(hover ? Margin.surface2 : .clear))
        .onHover { hover = $0 }
    }
}

// MARK: onboarding

struct OnboardingView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            VStack(alignment: .leading, spacing: 6) {
                Text("Echo on your Mac").font(.system(size: 22, weight: .semibold))
                Text("Echo saves the English messages you send, so your phone can show you a corrected version later. It needs two permissions to see when you send something and to read the finished message.")
                    .foregroundStyle(Margin.ink2).fixedSize(horizontal: false, vertical: true)
            }
            Step(n: 1, title: "Input Monitoring", done: model.inputMonitoring,
                 text: "Lets Echo notice Return and typing pauses. Keystrokes stay in memory and are never written to disk.") {
                Permissions.requestInputMonitoring()
                Permissions.openSettings("Privacy_ListenEvent")
            }
            Step(n: 2, title: "Accessibility", done: model.accessibility,
                 text: "Lets Echo read the text of the field you typed in, when you send it. Password fields and secure input are always skipped.") {
                Permissions.requestAccessibility()
                Permissions.openSettings("Privacy_Accessibility")
            }
            Step(n: 3, title: "Sign in with Google", done: model.signedIn,
                 text: "Use the same Google account as Echo on your phone. Until then, messages wait on this Mac.",
                 action: { model.signIn(from: Windows.shared.window(.onboarding)) }, button: "Sign in")
            if let e = model.signInError { Text(e).font(.caption).foregroundStyle(Margin.accent) }
            Text("Never captured: password fields, banking and password-manager apps, terminals and code editors, browser address bars. Change the list in Settings.")
                .font(.callout).foregroundStyle(Margin.ink3).fixedSize(horizontal: false, vertical: true)
            if model.permissionsOK && !model.trackerRunning {
                Text("Permissions granted, but the keyboard watcher couldn't start. Quit and reopen Echo.")
                    .font(.callout).foregroundStyle(Margin.amber)
            }
            Spacer()
            HStack {
                Toggle("Open Echo at login", isOn: Binding(get: { model.launchAtLogin }, set: { model.setLaunchAtLogin($0) }))
                Spacer()
                Button(model.permissionsOK ? "Done" : "Later") {
                    model.settings.onboarded = true
                    Windows.shared.close(.onboarding)
                }
                .keyboardShortcut(.defaultAction)
            }
        }
        .padding(28)
        .tint(Margin.accent)
        .onAppear { model.startTrackerIfAllowed() }
    }
}

struct Step: View {
    let n: Int
    let title: String
    let done: Bool
    let text: String
    var action: () -> Void
    var button = "Open Settings"

    init(n: Int, title: String, done: Bool, text: String, action: @escaping () -> Void, button: String = "Open Settings") {
        self.n = n; self.title = title; self.done = done; self.text = text; self.action = action; self.button = button
    }

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            ZStack {
                Circle().fill(done ? Margin.good.opacity(0.18) : Margin.surface2).frame(width: 28, height: 28)
                if done { Image(systemName: "checkmark").font(.system(size: 12, weight: .bold)).foregroundStyle(Margin.good) }
                else { Text("\(n)").font(.system(size: 13, weight: .semibold)).foregroundStyle(Margin.ink2) }
            }
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.headline)
                Text(text).font(.callout).foregroundStyle(Margin.ink2).fixedSize(horizontal: false, vertical: true)
            }
            Spacer()
            if done { Text("Done").foregroundStyle(Margin.good).font(.callout.weight(.medium)) }
            else { Button(button, action: action) }
        }
    }
}

// MARK: settings

struct SettingsView: View {
    var body: some View {
        TabView {
            GeneralSettings().tabItem { Label("General", systemImage: "gearshape") }
            CaptureSettings().tabItem { Label("Capture", systemImage: "text.bubble") }
            AppsSettings().tabItem { Label("Apps", systemImage: "app.badge.checkmark") }
        }
        .padding(20)
        .tint(Margin.accent)
    }
}

struct GeneralSettings: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        Form {
            Section("Account and sync") {
                if let email = model.sync.email {
                    LabeledContent("Signed in", value: email)
                    LabeledContent("Waiting to sync", value: "\(model.sync.queued)")
                    LabeledContent("Last sync", value: model.sync.lastSync?.formatted(date: .abbreviated, time: .shortened) ?? "Never")
                    if let e = model.sync.error { Text(e).font(.caption).foregroundStyle(Margin.accent) }
                    HStack {
                        Button("Sync now") { model.syncNow() }
                        Button("Sign out") { model.signOut() }
                    }
                } else {
                    Text("Sign in with the Google account you use in Echo on the phone.").foregroundStyle(Margin.ink2)
                    Button("Sign in with Google") { model.signIn(from: Windows.shared.window(.settings)) }
                    if let e = model.signInError ?? model.sync.error { Text(e).font(.caption).foregroundStyle(Margin.accent) }
                }
            }
            Section("Permissions") {
                LabeledContent("Input Monitoring", value: model.inputMonitoring ? "Granted" : "Missing")
                LabeledContent("Accessibility", value: model.accessibility ? "Granted" : "Missing")
                if !model.permissionsOK { Button("Set up…") { Windows.shared.show(.onboarding) } }
            }
            Section("Startup") {
                Toggle("Open Echo at login", isOn: Binding(get: { model.launchAtLogin }, set: { model.setLaunchAtLogin($0) }))
            }
            Section("Correct now") {
                TextField("MCP folder", text: $model.settings.mcpDir)
                Text(model.runnerInstalled
                     ? "\"Correct now\" runs the local-LLM runner from this folder (npm run runner)."
                     : "Runner not found here. Install it with npm install in the repo's mcp folder.")
                    .font(.caption).foregroundStyle(Margin.ink3)
            }
        }
        .formStyle(.grouped)
    }
}

struct CaptureSettings: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        Form {
            Section {
                Stepper("At least \(model.settings.minWords) words", value: $model.settings.minWords, in: 1...20)
                VStack(alignment: .leading) {
                    Slider(value: Binding(get: { Double(model.settings.englishPercent) },
                                          set: { model.settings.englishPercent = Int($0.rounded()) }), in: 30...100, step: 5) {
                        Text("English words")
                    }
                    Text("At least \(model.settings.englishPercent)% of words must be English. Messages below that are counted on this Mac and never uploaded.")
                        .font(.caption).foregroundStyle(Margin.ink3)
                }
            } header: { Text("Filters") } footer: {
                Text("URLs, email addresses, numbers, OTPs and code are always skipped. The same text from the same app within 10 minutes is saved once.")
                    .font(.caption).foregroundStyle(Margin.ink3)
            }
            Section("When messages are captured") {
                Text("When you press Return and the app clears the field (sent), when you move to another field or app with text left in it, and after 20 seconds without typing. Drafts wait 5 minutes before they upload, so the finished message can replace them.")
                    .font(.callout).foregroundStyle(Margin.ink2).fixedSize(horizontal: false, vertical: true)
            }
            Section("Pause") {
                if model.paused {
                    Button("Resume capture") { model.pause(.none) }
                } else {
                    HStack {
                        Button("1 hour") { model.pause(.oneHour(from: Date())) }
                        Button("Until tomorrow") { model.pause(.untilTomorrow(from: Date())) }
                        Button("Until resumed") { model.pause(.indefinitely) }
                    }
                }
            }
        }
        .formStyle(.grouped)
    }
}

struct AppsSettings: View {
    @EnvironmentObject var model: AppModel
    @State private var newId = ""

    struct Row: Identifiable, Hashable {
        let id: String
        let name: String
        let isDefault: Bool
    }

    var rows: [Row] {
        let p = model.policy
        var ids = p.defaults.union(p.denied)
        for app in NSWorkspace.shared.runningApplications where app.activationPolicy == .regular {
            if let b = app.bundleIdentifier { ids.insert(b) }
        }
        ids.remove(AppPolicy.ownBundleId)
        return ids.map { Row(id: $0, name: Self.name($0), isDefault: p.defaults.contains($0)) }
            .sorted { (model.policy.isDenied($0.id) ? 0 : 1, $0.name.lowercased()) < (model.policy.isDenied($1.id) ? 0 : 1, $1.name.lowercased()) }
    }

    static func name(_ id: String) -> String {
        if let url = NSWorkspace.shared.urlForApplication(withBundleIdentifier: id) {
            return FileManager.default.displayName(atPath: url.path).replacingOccurrences(of: ".app", with: "")
        }
        return id
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Echo never captures from apps turned off here. Password managers, Keychain Access, terminals and code editors are off by default; banking and password apps are always off.")
                .font(.callout).foregroundStyle(Margin.ink2).fixedSize(horizontal: false, vertical: true)
            List(rows) { r in
                let locked = AppPolicyKeyword.denied(r.id)
                Toggle(isOn: Binding(get: { !model.policy.isDenied(r.id) }, set: { model.setDenied(r.id, !$0) })) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(r.name)
                        Text(r.id + (r.isDefault ? " · default off" : "") + (locked ? " · always off" : ""))
                            .font(.caption).foregroundStyle(Margin.ink3)
                    }
                }
                .disabled(locked)
            }
            HStack {
                TextField("Bundle id to turn off, e.g. com.example.app", text: $newId)
                Button("Turn off") {
                    let id = newId.trimmingCharacters(in: .whitespaces)
                    if !id.isEmpty { model.setDenied(id, true) }
                    newId = ""
                }
                .disabled(newId.trimmingCharacters(in: .whitespaces).isEmpty)
            }
        }
    }
}

/// Mirrors the keyword rule in `AppPolicy` so the settings list can show "always off".
enum AppPolicyKeyword {
    static func denied(_ id: String) -> Bool {
        AppPolicy(defaults: []).isDenied(id)
    }
}
