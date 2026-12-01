# Echo for Mac

The menu-bar tracker: it saves the English messages you send on the Mac into the same Firestore user
as the phone, as `pending` entries with `source: mac`, so the MCP server corrects them with the rest.

## Build and install

```sh
cd mac
./build.sh install     # release build → build/Echo.app → /Applications/Echo.app, relaunched
swift test             # filters (shared fixtures), privacy rules, capture sessions, queue, REST encoding
```

`GoogleService-Info.plist` (the "Echo Mac" Apple app in your Firebase project) is
git-ignored. Download it from Firebase console → Project settings → Your apps, or:

```sh
firebase apps:sdkconfig IOS <APP_ID> --project <your-project-id> -o mac/GoogleService-Info.plist
```

The app is signed with the shared self-signed "Local Code Signing" certificate, so the two
permissions survive rebuilds. Tests against the Firestore emulator (run in CI too):

```sh
firebase emulators:exec --config firebase.json --project demo-echo --only firestore "cd mac && swift test"
```

## First run

1. **Input Monitoring**: a listen-only `CGEventTap` on key-downs and clicks, only to know when a
   message is finished.
2. **Accessibility**: reads the focused field's `AXValue` at that moment.
3. **Sign in with Google** (the same account as the phone). Until then entries wait in the local queue.

The menu-bar icon shows a warning while a permission is missing; the app keeps checking and starts
by itself once both are granted.

## When a message is captured

- **Return / Enter / Cmd+Enter**: read the field now and again 350 ms later. If the field emptied or
  changed, the message was sent: capture it (uploaded right away). If it still holds the text plus a
  newline (Notes, a mail body), it was a newline: keep going. Shift+Enter is always a newline.
- **Focus moves** to another field or app with text left in it, and **20 s idle** after typing:
  captured as a draft that waits 5 minutes before upload, and is replaced by the finished message if
  that comes in time.
- Chat apps clear the field as soon as they handle Return, often before the read lands. The tracker
  reads the field 300 ms after the last key and adds any keys typed since, so the last read plus the
  keystroke buffer gives the full message.
- **No `AXValue`** (some Electron and web fields): the text is rebuilt from the keystroke buffer
  (backspace, Option+Backspace, Cmd+Backspace; reset by clicks, arrows, Cmd+A, paste and undo) and
  marked `captureMethod: reconstructed`.
- Text that was already in the field before you typed (a draft, a quote) is taken off, so only what
  you typed is captured.
- Then the same filters as Android (`shared/capture-rules.json` + `shared/wordlist/en_words.txt`):
  at least 4 words, at least 70% English (below that: counted on the Mac, never uploaded), no
  URL/email/number/OTP/code, and the same text from the same app within 10 minutes once.

## Privacy (tests in `Tests/EchoCoreTests/PrivacyTests.swift`)

- Never: `AXSecureTextField`, anything while macOS secure input is on, Echo itself, apps without a
  bundle id.
- Denylist (`mac.denyBundleIds`): password managers, Keychain Access, Passwords, Terminal, iTerm,
  Warp, kitty, Ghostty, Xcode, VS Code, Cursor, JetBrains IDEs, Android Studio, Zed. Editable in
  Settings → Apps. Bundle ids containing password, keychain, bank, wallet, authenticator, terminal,
  iterm or jetbrains are always off.
- Browsers (`mac.browserBundleIds`): only fields inside the page (`AXWebArea`) are captured, never the
  address bar or other window chrome. Address-bar-like fields in toolbars are skipped in every app.
- Keystrokes live only in memory for the current field and are dropped after each capture. Only
  committed entries go to disk: `~/Library/Application Support/Echo/echo.sqlite` (mode 600).
- Pause from the menu: 1 hour, until tomorrow, or until resumed.

## How it talks to Firebase

Over the REST APIs, not the Firebase Apple SDK (decision 2026-11-27: the SDK's Auth needs a Keychain
access group, which needs a paid Apple team; REST also keeps the app small):

- Google sign-in: OAuth code + PKCE in `ASWebAuthenticationSession` with the iOS OAuth client Firebase
  made for the app, redirect `com.googleusercontent.apps.…:/oauth2redirect`.
- Firebase Auth: `accounts:signInWithIdp` → uid (same as Android for the same Google account),
  refreshed through `securetoken.googleapis.com`. The session sits in the login Keychain.
- Firestore: `POST users/{uid}/entries?documentId={id}` (409 = already there, so a retry never resets
  a corrected entry), `DELETE` for entries deleted from the menu.

## Correct now

Runs `npm run runner` in the MCP folder (Settings → General; default `~/workspace/apps/echo/mcp`) in a
login shell, and shows the last lines of its output. Hidden when the runner isn't installed there.
