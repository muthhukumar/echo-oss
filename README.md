# Echo

An Android keyboard that is good enough to replace Gboard, learns how you write, and saves the
English messages you send so a local LLM can correct them and you can learn from your own mistakes.
A small macOS menu-bar app does the same capture on the Mac.

> [!IMPORTANT]
> **This is a self-hosted template, not a hosted service.**
>
> I built Echo for my own use and publish the source so you can run your own copy.
>
> - There is **no public instance**, no sign-up, and no account you can use.
> - I **do not provide** Firebase credentials, API keys, or access to my project or machine.
> - I **do not publish an APK** for general use. You build the app yourself.
> - It is provided **as-is**: no uptime, support, or update guarantee.
>
> To use Echo you need **a Firebase project you own** and **a local LLM endpoint you run**. The
> steps below walk you through both.
>
> **Echo is invasive by design.** It is a keyboard: it can see everything you type outside password
> fields, and it stores the messages it decides are finished. Read
> [Privacy and ethics](#privacy-and-ethics) before you install it.

**Status:** personal project. Android keyboard + companion app, macOS tracker, and a Node MCP
server/runner.

## Parts

| Part | Path | What it does |
|---|---|---|
| Android keyboard | `android/` | IME with swipe typing, suggestions, autocorrect and on-device learning |
| Android companion | `android/` | Review corrections, drills, spelling cards and a weekly report |
| macOS tracker | `mac/` | Menu-bar app that captures finished messages on the Mac |
| MCP server | `mcp/server/` | Tools for a local LLM: fetch pending messages, save validated corrections |
| MCP runner | `mcp/runner/` | Headless nightly batch that calls a local OpenAI-compatible endpoint |

They talk only through Firestore, so the phone, the Mac and the LLM never need to be online at the
same time.

## What's inside

- **Keyboard** — QWERTY with an optional number row, symbol pages, long-press accents, shift/caps,
  field-aware layouts (email, URL, number), and the field's own IME action
- **Swipe typing** — a gesture decoder on the same dictionary and personal learning as tap typing;
  backspace after a swipe deletes the whole word
- **Suggestions** — three slots, personal unigram/bigram/trigram learning with recency weighting,
  autocorrect Off / Modest / Aggressive, and backspace to undo a correction
- **Editing** — cursor movement on the space bar, hold-to-repeat backspace, word deletion, a
  text-editing panel, clipboard history, emoji search, one-handed mode
- **Empty-box suggestions** — what you usually type first in that app at that time of day
- **Companion app** — saved messages, corrections, drills, weekly report and spelling cards
- **Mac tracker** — captures messages in Slack, Teams and Chrome; queues locally when offline
- **Local LLM only** — corrections come from an OpenAI-compatible endpoint on your own machine, not
  a cloud API

## Architecture

```
Android keyboard ──┐
Android companion ─┤
macOS tracker ─────┴──► your Firebase project
                          ├─ Authentication
                          └─ Cloud Firestore
                                 ▲
                                 │
                    MCP server / runner ──► local LLM (DeepSeek via an
                                            OpenAI-compatible endpoint)
```

Firestore is the only shared state. The MCP server uses a Firebase **service account** in this
design, so it can administer corrections; keep that key on the machine that runs it.

## Privacy and ethics

Echo records what you type. That is the product, and it is why this is a build-it-yourself
template.

- **Password fields are excluded**, and sensitive clipboard items are never stored.
- **Everything else is learned, including fields apps mark as "no learning" and incognito
  windows.** That was a deliberate choice for a personal keyboard. If that is not what you want,
  change it in `android/engine` and the capture filters before you install it.
- Captured messages go to **your** Firestore. I cannot see them.
- The LLM runs locally. Do not point `ECHO_LLM_BASE_URL` at a cloud provider unless you accept
  sending your messages there.
- **Do not install this on someone else's phone**, and do not use it to monitor another person.
  A keyboard sees bank details, private messages and passwords typed into the wrong field.
- The Mac tracker needs **Input Monitoring** and **Accessibility**, which are broad permissions.
  Read `mac/README.md` before granting them.

## Requirements

| | Required | Notes |
|---|---|---|
| JDK | 17 | Android build |
| Android Studio | Latest stable | Or the command-line SDK |
| Android device | 10+ (`minSdk` 29) | `targetSdk` 37 |
| Firebase project | Yes | Auth + Firestore |
| Node.js | 22.18+ | MCP server and runner (runs TypeScript directly) |
| macOS | 14+ | Mac tracker (Swift) |
| Xcode command line tools | Yes | Mac tracker |
| Local LLM | Yes | Any OpenAI-compatible endpoint (DeepSeek R1 or similar) |

Firebase's free Spark plan is enough for one person. See
[Firebase pricing](https://firebase.google.com/pricing) for current quotas.

## 1. Firebase

1. Create a project at <https://console.firebase.google.com>.
2. **Add an Android app** using your `applicationId`.
3. Add your debug and release SHA-1/SHA-256 (`cd android && ./gradlew signingReport`).
4. Download `google-services.json` to `android/app/google-services.json`. It is git-ignored.
5. Enable **Authentication**. Email/password is the simplest; the Android app supports it.
6. Create **Firestore** in production mode.
7. Deploy `firebase/firestore.rules` (`firebase deploy --only firestore:rules`). The checked-in
   `.firebaserc` points at my project — replace it.
8. If you want the Mac tracker, add a **macOS app** in the same project and download its
   `GoogleService-Info.plist` to `mac/GoogleService-Info.plist` (git-ignored).

## 2. Build the Android app

```bash
git clone https://github.com/muthhukumar/echo-oss.git
cd echo-oss/android

# Recommended: change app/build.gradle.kts
#   applicationId = "com.muthukumar.echo"
# to something you own, and register that ID in Firebase.

./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then enable it: **Settings → System → Languages & input → On-screen keyboard → Manage keyboards →
Echo**, and switch to it with the keyboard picker.

Release build, signed with **your** key — create a git-ignored `android/keystore.properties`:

```properties
storeFile=your-release.keystore
storePassword=…
keyAlias=…
keyPassword=…
```

then `./gradlew assembleRelease`.

## 3. Build the Mac tracker

```bash
cd echo/mac
./build.sh install     # release build → /Applications/Echo.app
```

First run asks for **Input Monitoring** and **Accessibility**, then Google sign-in with the same
account as the phone. The menu-bar icon shows a warning until both permissions are granted.

## 4. Run the MCP server and runner

```bash
cd echo/mcp
npm install
```

Create a service account key in **Firebase → Project settings → Service accounts**, save it to
`~/.config/echo/service-account.json`, and `chmod 600` it.

```bash
export ECHO_SERVICE_ACCOUNT="$HOME/.config/echo/service-account.json"
npm start                 # MCP server over stdio
npm run start:http        # or Streamable HTTP on 127.0.0.1
```

For the headless runner, point it at your local model:

```bash
export ECHO_LLM_BASE_URL="http://127.0.0.1:11434/v1"
export ECHO_LLM_MODEL="deepseek-r1:14b"
npm run runner
```

`npm run runner:install` installs a launchd job for a nightly run. See `mcp/README.md` for the full
environment table.

## Configuration

| Setting | Where | Default | Notes |
|---|---|---|---|
| `applicationId` | `android/app/build.gradle.kts` | `com.muthukumar.echo` | Change it; must match Firebase |
| Firebase config | `android/app/google-services.json` | none | Yours, git-ignored |
| Mac Firebase config | `mac/GoogleService-Info.plist` | none | Yours, git-ignored |
| Firestore rules | `firebase/firestore.rules` | single-user | Review before sharing |
| Firebase project | `.firebaserc` | mine | **Replace it** |
| Service account | `~/.config/echo/service-account.json` | none | Never commit |
| LLM endpoint | `ECHO_LLM_BASE_URL` | none | Must be local; the runner refuses a cloud URL |
| LLM model | `ECHO_LLM_MODEL` | none | Any OpenAI-compatible model |

## Data ownership

- **You own your data.** Captured messages and corrections live in your Firestore project.
- The Mac tracker queues locally when offline; the phone syncs in the background with WorkManager.
- I cannot see or recover anything. There is no server of mine in the path.
- Deleting app data on the phone does not delete Firestore. Clear the user's documents yourself if
  you want a clean slate.

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| Keyboard does not appear | Not enabled as an IME | Settings → Languages & input → Manage keyboards |
| Nothing is captured | Capture paused | Toolbar → capture toggle |
| Mac tracker sees nothing | Permissions missing | Grant Input Monitoring and Accessibility, then relaunch |
| Mac sign-in fails | Not signed in / wrong account | Menu-bar icon → sign in |
| MCP server exits | Service account missing | Set `ECHO_SERVICE_ACCOUNT` |
| Runner rejects the endpoint | URL is not local | Point `ECHO_LLM_BASE_URL` at `127.0.0.1` |
| `PERMISSION_DENIED` | Rules not deployed | `firebase deploy --only firestore:rules` |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Same app ID, different key | Uninstall or change `applicationId` |

## License

MIT. See [LICENSE](LICENSE). Bundled third-party assets and their licenses are listed in
[NOTICE](NOTICE).

The license covers the code. If you publish your own build, please use a different app name and
icon so users do not confuse it with mine.

## Security

Please **do not open public issues for vulnerabilities**. Report them privately with GitHub's
[private vulnerability reporting](../../security/advisories/new). I do not run a public instance,
so reports should be about the code itself.

Your real security boundary is your Firestore rules, not the Firebase config. The config is
embedded in every APK and is not a secret; lock the rules to your UID. The Firebase **service
account** used by the MCP server is a real secret: keep it off the repo and out of the phone.

## Contributing

This is a personal project published as a template. **I am not accepting pull requests or feature
requests**, and issues are not monitored. Fork it and make it your own. That is what it is for.
