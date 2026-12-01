import Foundation
import Testing
@testable import EchoCore

@Suite struct KeystrokeBufferTests {
    func typed(_ keys: [KeyInput]) -> KeystrokeBuffer {
        var b = KeystrokeBuffer()
        keys.forEach { b.apply($0) }
        return b
    }

    @Test func typingAndBackspace() {
        #expect(typed([.text("hellp"), .backspace, .text("o")]).text == "hello")
    }

    @Test func optionBackspaceDeletesAWord() {
        #expect(typed([.text("see you tomorrow "), .wordBackspace]).text == "see you ")
        #expect(typed([.text("see you, "), .wordBackspace]).text == "see ")
    }

    @Test func commandBackspaceDeletesTheLine() {
        #expect(typed([.text("first line"), .enter(shift: true, command: false), .text("second"), .lineBackspace]).text == "first line\n")
        #expect(typed([.text("all of it"), .lineBackspace]).text == "")
    }

    @Test func resetMarksIncomplete() {
        let b = typed([.text("abc"), .reset, .text("def")])
        #expect(b.text == "def")
        #expect(!b.complete)
        #expect(typed([.reset, .text("x")]).complete)   // nothing lost
    }

    @Test func controlCharactersIgnored() {
        #expect(typed([.text("a\u{01}b\tc")]).text == "ab\tc")
    }

    @Test func plainEnterAddsNothing() {
        #expect(typed([.text("hi"), .enter(shift: false, command: false)]).text == "hi")
    }
}

@Suite struct CaptureSessionTests {
    let t0 = Date(timeIntervalSince1970: 1_800_000_000)

    func session() -> CaptureSession { CaptureSession(fieldKey: 1, bundleId: "com.tinyspeck.slackmacgap", appName: "Slack") }

    func type(_ s: inout CaptureSession, _ text: String, at: Date? = nil) {
        for ch in text { s.typed(.text(String(ch)), at: at ?? t0) }
    }

    @Test func freshReadAtReturnWins() {
        var s = session()
        type(&s, "I will send it today")
        s.observed("I will send it today", bufferAtRequest: s.buffer.text)
        let c = s.commit(current: "I will send it today", trigger: .sent, at: t0)
        #expect(c?.text == "I will send it today")
        #expect(c?.method == .fieldRead)
    }

    @Test func appClearedFieldUsesShadowPlusKeysTypedSince() {
        var s = session()
        type(&s, "I will send the rep")
        s.observed("I will send the rep", bufferAtRequest: s.buffer.text)
        type(&s, "ort today")           // typed after the last read, then Return; the app cleared it
        let c = s.commit(current: "", trigger: .sent, at: t0)
        #expect(c?.text == "I will send the report today")
        #expect(c?.method == .fieldRead)
    }

    @Test func shadowOnlyWhenBufferCantVouch() {
        var s = session()
        type(&s, "please check the doc")
        s.observed("please check the doc", bufferAtRequest: s.buffer.text)
        s.typed(.reset, at: t0)          // clicked somewhere in the middle
        type(&s, "XYZ")
        #expect(s.commit(current: nil, trigger: .sent, at: t0)?.text == "please check the doc")
    }

    @Test func reconstructedWhenAXUnavailable() {
        var s = session()
        type(&s, "can you join the calk")
        s.typed(.backspace, at: t0)
        type(&s, "l now")
        s.observed(nil, bufferAtRequest: s.buffer.text)
        let c = s.commit(current: nil, trigger: .sent, at: t0)
        #expect(c?.text == "can you join the call now")
        #expect(c?.method == .reconstructed)
        #expect(c?.backspaces == 1)
    }

    @Test func textAlreadyInTheFieldIsNotOurs() {
        var s = session()
        s.typed(.text("T"), at: t0)
        // First read: a draft was there before we typed "T".
        s.observed("Draft line. T", bufferAtRequest: "T")
        type(&s, "hanks for the update")
        #expect(s.commit(current: "Draft line. Thanks for the update", trigger: .focusLost, at: t0)?.text == " Thanks for the update")
    }

    @Test func replyAboveAQuote() {
        var s = session()
        s.typed(.text("S"), at: t0)
        s.observed("S\n> On Monday you wrote", bufferAtRequest: "S")
        // Typed at the start: the quote below is the baseline and is taken off the end.
        type(&s, "ounds good to me")
        let c = s.commit(current: "Sounds good to me\n> On Monday you wrote", trigger: .sent, at: t0)
        #expect(c?.text == "Sounds good to me\n")
    }

    @Test func nothingTypedNothingCaptured() {
        var s = session()
        s.observed("Text someone else wrote", bufferAtRequest: "")
        #expect(s.commit(current: "Text someone else wrote", trigger: .focusLost, at: t0) == nil)
    }

    @Test func afterSendTheNextMessageStartsClean() {
        var s = session()
        type(&s, "first message here")
        s.observed("first message here", bufferAtRequest: s.buffer.text)
        _ = s.commit(current: "", trigger: .sent, at: t0)
        type(&s, "second message here")
        #expect(s.commit(current: "second message here", trigger: .sent, at: t0)?.text == "second message here")
    }

    @Test func durationFromFirstToLastKey() {
        var s = session()
        type(&s, "abc", at: t0)
        type(&s, "def", at: t0.addingTimeInterval(2.5))
        #expect(s.commit(current: "abcdef", trigger: .sent, at: t0.addingTimeInterval(9))?.durationMs == 2500)
    }

    @Test func idleKeepsTheSessionGoing() {
        var s = session()
        type(&s, "a long mail body")
        #expect(s.commit(current: "a long mail body", trigger: .idle, at: t0) != nil)
        #expect(s.hasTyping)
        type(&s, " and more")
        #expect(s.commit(current: "a long mail body and more", trigger: .focusLost, at: t0)?.text == "a long mail body and more")
    }

    @Test func enterSentOrNewline() {
        #expect(CaptureSession.enterSent(before: "hello there", after: ""))              // chat cleared it
        #expect(CaptureSession.enterSent(before: "hello there", after: nil))             // field gone
        #expect(CaptureSession.enterSent(before: "", after: ""))
        #expect(!CaptureSession.enterSent(before: "hello there", after: "hello there\n")) // Notes, mail body
        #expect(!CaptureSession.enterSent(before: "", after: "x"))
        #expect(CaptureSession.enterSent(before: "hello there", after: "something else")) // replaced
    }
}

@Suite struct RecorderTests {
    let clock = TestClock()

    func recorder() throws -> Recorder {
        let c = clock
        return Recorder(store: try EntryStore(path: nil), filter: Repo.filter(), device: "test-mac", clock: { c.now })
    }

    func cand(_ text: String, _ trigger: Trigger = .sent) -> Candidate {
        Candidate(text: text, method: .fieldRead, trigger: trigger, backspaces: 2, durationMs: 1200)
    }

    let msg = "I will send the report by tomorrow evening"

    @Test func savesAnUploadableMessage() throws {
        let r = try recorder()
        guard case .saved(let e) = try r.record(cand(msg), bundleId: "com.tinyspeck.slackmacgap", appName: "Slack", fieldKey: 1) else {
            Issue.record("not saved"); return
        }
        #expect(e.text == msg)
        #expect(e.wordCount == 8)
        #expect(e.readyAt == clock.now)
        #expect(e.hash == EntryFilter.hash(msg))
        #expect(try r.store.unsynced(readyBy: clock.now).map(\.id) == [e.id])
    }

    @Test func sameTextSameAppWithinTenMinutesOnce() throws {
        let r = try recorder()
        _ = try r.record(cand(msg), bundleId: "a", appName: "A", fieldKey: 1)
        clock.advance(9 * 60)
        #expect(try r.record(cand("  " + msg), bundleId: "a", appName: "A", fieldKey: 1) == .duplicate)
        // Another app is a different message.
        if case .saved = try r.record(cand(msg), bundleId: "b", appName: "B", fieldKey: 2) {} else { Issue.record("other app") }
        clock.advance(2 * 60)
        if case .saved = try r.record(cand(msg), bundleId: "a", appName: "A", fieldKey: 1) {} else { Issue.record("after window") }
    }

    @Test func tanglishCountedNotStored() throws {
        let r = try recorder()
        #expect(try r.record(cand("seri da naan apram call panren"), bundleId: "a", appName: "A", fieldKey: 1) == .local)
        #expect(try r.store.recent().isEmpty)
        #expect(try r.store.dayCount(day: Recorder.day(clock.now), kind: "local") == 1)
    }

    @Test func skippedNotStored() throws {
        let r = try recorder()
        #expect(try r.record(cand("ok"), bundleId: "a", appName: "A", fieldKey: 1) == .skipped("too-short"))
        #expect(try r.record(cand("OTP 4K9X2B"), bundleId: "a", appName: "A", fieldKey: 1) == .skipped("otp"))
        #expect(try r.store.recent().isEmpty)
    }

    @Test func draftWaitsAndIsReplacedByTheFinishedMessage() throws {
        let r = try recorder()
        guard case .saved(let draft) = try r.record(cand("I will send the report", .idle), bundleId: "a", appName: "A", fieldKey: 7) else {
            Issue.record("draft"); return
        }
        #expect(draft.readyAt == clock.now.addingTimeInterval(300))
        #expect(try r.store.unsynced(readyBy: clock.now).isEmpty)
        clock.advance(30)
        guard case .saved(let done) = try r.record(cand(msg), bundleId: "a", appName: "A", fieldKey: 7) else {
            Issue.record("final"); return
        }
        #expect(try r.store.recent().map(\.id) == [done.id])
    }

    @Test func uploadedDraftIsKept() throws {
        let r = try recorder()
        guard case .saved(let draft) = try r.record(cand("I will send the report", .focusLost), bundleId: "a", appName: "A", fieldKey: 7) else { return }
        try r.store.markSynced(draft.id, at: clock.now)
        _ = try r.record(cand(msg), bundleId: "a", appName: "A", fieldKey: 7)
        #expect(try r.store.recent().count == 2)
    }

    @Test func pauses() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        #expect(Pause.oneHour(from: now).isPaused(at: now.addingTimeInterval(3599)))
        #expect(!Pause.oneHour(from: now).isPaused(at: now.addingTimeInterval(3600)))
        #expect(Pause.indefinitely.isPaused(at: now))
        #expect(!Pause.none.isPaused(at: now))
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "Asia/Kolkata")!
        let p = Pause.untilTomorrow(from: now, calendar: cal)
        guard case .until(let d) = p else { Issue.record("until"); return }
        #expect(cal.component(.hour, from: d) == 0)
        #expect(d > now && d.timeIntervalSince(now) <= 86400)
    }
}

@Suite struct StoreTests {
    func entry(_ text: String, at: Date, ready: Date? = nil) -> Entry {
        Entry(text: text, appId: "a", appName: "A", device: "d", createdAt: at, wordCount: 5, englishScore: 1,
              hash: EntryFilter.hash(text), backspaces: 0, tappedWords: 5, durationMs: 10, captureMethod: .reconstructed,
              readyAt: ready ?? at)
    }

    @Test func roundTripAndSyncState() throws {
        let s = try EntryStore(path: nil)
        let t = Date(timeIntervalSince1970: 1_800_000_000.25)
        let e = entry("one two three four five", at: t)
        try s.insert(e)
        #expect(try s.get(e.id) == e)
        #expect(try s.unsyncedCount() == 1)
        try s.markSynced(e.id, at: t)
        #expect(try s.unsyncedCount() == 0)
        #expect(try !s.deleteIfUnsynced(e.id))
    }

    @Test func deletingAnUploadedEntryQueuesTheRemoteDelete() throws {
        let s = try EntryStore(path: nil)
        let t = Date()
        let a = entry("a a a a", at: t), b = entry("b b b b", at: t)
        try s.insert(a); try s.insert(b)
        try s.markSynced(a.id, at: t)
        try s.delete(a.id)
        try s.delete(b.id)
        #expect(try s.pendingDeletes() == [a.id])
        #expect(try s.recent().isEmpty)
        try s.clearPendingDelete(a.id)
        #expect(try s.pendingDeletes().isEmpty)
    }

    @Test func readyOrder() throws {
        let s = try EntryStore(path: nil)
        let t = Date(timeIntervalSince1970: 1_800_000_000)
        try s.insert(entry("later later later later", at: t, ready: t.addingTimeInterval(300)))
        try s.insert(entry("now now now now", at: t.addingTimeInterval(1)))
        #expect(try s.unsynced(readyBy: t.addingTimeInterval(1)).map(\.text) == ["now now now now"])
        #expect(try s.nextReadyAt() == t.addingTimeInterval(1))
    }

    @Test func onDiskFileIsPrivate() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let path = dir.appendingPathComponent("echo.sqlite").path
        _ = try EntryStore(path: path)
        let attrs = try FileManager.default.attributesOfItem(atPath: path)
        #expect((attrs[.posixPermissions] as? Int) == 0o600)
        try? FileManager.default.removeItem(at: dir)
    }
}
