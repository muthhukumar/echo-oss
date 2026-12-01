# English Learning Keyboard — Build Spec

Nov 26, 2026 · @Muthu

## Overview

Build a native Android keyboard good enough to replace Gboard. It also saves the English messages I send, and a local LLM (DeepSeek, connected through an MCP server) rewrites them in proper English so I learn from my own mistakes. A small Swift menu-bar app does the same capture on my Mac. App name: **Echo**.

**Goals**

- A daily-driver keyboard with everything a typical keyboard has, including swipe (gesture) typing.
- The keyboard learns my words and phrases and predicts the next word.
- Capture finished English messages from the phone and the Mac into Firestore.
- Corrections come only from a local LLM through MCP. No cloud LLM API.
- A companion app (inside the same Android app) to review corrections, practise and track progress.

**Not in v1**

- A real-time "rewrite this" button on the keyboard.
- A Tamil-script layout. English QWERTY only; Tanglish typed on QWERTY is learned for prediction but never sent for correction.
- Play Store release. The app is for my own use, sideloaded and updated through my Parcel updater.
- Multiple users.

## System architecture

The parts talk only through Firestore, so the phone, the Mac tracker and the LLM never need to be online at the same time.

&#91;embedded content: System architecture · 5 parts, Firestore in the middle\]

1. I send a message. The keyboard (or the Mac tracker) applies the privacy rules and filters, saves the entry locally, and syncs it to Firestore as `pending`.
2. DeepSeek, running in an MCP host or started by the nightly runner, calls `get_pending_entries` and returns a correction for each entry through `save_correction`.
3. The MCP server validates each correction, saves it, creates review cards and updates the daily stats.
4. The companion app syncs the corrections and cards, and I review them.

## Android keyboard: core typing features

The keyboard is an `InputMethodService` that must feel as fast and complete as Gboard. If typing is annoying I will stop using it, and then nothing gets captured.

**Layout and keys**

- English QWERTY, with an optional number row.
- Symbol pages (`?123` and `=\<`). Long-press shows alternate characters and accents, with hint labels on the keys.
- Shift: tap for one capital, double-tap for caps lock. Auto-capitalise sentence starts, following the field's cap flags.
- Adapt to the field's `inputType`: an `@` and `.com` key for email fields, `/` and `.com` for URLs, a numpad for number and phone fields.
- The action key shows the field's IME action (Send, Go, Search, Done, Next) with the matching icon.

**Swipe (gesture) typing: required in v1**

- Swipe across letters to type a word. Draw the trail while swiping. Put the best word in the text and the alternatives in the suggestion strip.
- Backspace right after a swiped word deletes the whole word.
- The decoder must use the same dictionary and personal learning as tap typing.
- Implement or adapt an open-source decoder (FlorisBoard's glide typing or AOSP LatinIME are good references). Do not use closed or proprietary gesture libraries.

**Suggestions and autocorrect**

- A suggestion strip with 3 slots; the middle one is the best guess. Tap to commit. Long-press a learned word to forget it.
- Autocorrect strength setting: Off, Modest, Aggressive.
- Backspace right after an autocorrection undoes it, and that word is not corrected again in that spot.
- Never autocorrect a word I have used often (see the next section).

**Editing helpers**

- Swipe left or right on the space bar to move the cursor. Long-press space to switch keyboards.
- Hold backspace to repeat, getting faster. Swipe left from backspace to select and delete whole words.
- Double-space inserts ". ".
- A text-editing panel: arrow keys, select all, cut, copy, paste, undo.

**Toolbar (above the keys)**

- Clipboard, emoji, capture pause toggle (with a small indicator dot while capture is on), one-handed mode, settings, and a button to switch to voice typing.
- Clipboard history: recent items, pinning, unpinned items expire after 1 hour, and items Android marks as sensitive are never stored.
- Emoji panel: categories, recently used, search.

**Look and feel**

- Light and dark themes that follow the system, an optional Material You colour mode, and a key-border toggle.
- Adjustable keyboard height, one-handed mode (left or right), key-press popup preview.
- Haptics and key sounds with adjustable strength.

**Performance targets**

- From key press to drawn key and committed text: under 16 ms.
- Keyboard opens in under 300 ms after the first load.
- No network calls from the typing path. Syncing runs in the background with WorkManager.

## On-device learning and next-word prediction

All learning happens on the phone, with no LLM involved. It runs a bundled English dictionary plus personal word and phrase statistics built from what I commit.

**Dictionaries**

- Main dictionary: a bundled English word list with frequencies (open-source, for example the AOSP or HeliBoard lists), stored in a compact trie or binary format that loads fast.
- Bundled bigrams (common word pairs) for next-word prediction before any personal data exists.
- Personal dictionary: a word not in the main dictionary is learned after I commit it 2 times. This covers names, Tanglish words like "da" and "illa", and work terms. It can be viewed, edited and deleted in the app.

**Personal language model**

- Keep unigram, bigram and trigram counts of committed words in Room, with timestamps for recency weighting.
- After a space or punctuation, show the 3 most likely next words. Score them from personal n-grams (weighted by recency) plus the bundled bigrams.
- While typing a word, rank completions by prefix match, personal frequency and the previous word.
- Use the same scores for swipe-typing alternatives and autocorrect candidates.
- A word with a personal count of 3 or more is never autocorrected away.

**Learning rules**

- Never learn in password fields, in fields with `IME_FLAG_NO_PERSONALIZED_LEARNING`, or in incognito mode.
- Settings: "Clear learned data", and export/import of learned data as JSON.
- Optional (on by default): back up the personal dictionary and n-grams to Firestore so they survive a reinstall.

**Later, not v1:** a small on-device neural language model for better predictions.

## Capture pipeline and privacy rules

An **entry** is the final text of one message when I send it, not a stream of keystrokes. Entries are saved locally first, filtered on the device, then synced to Firestore.

**When to capture (Android)**

1. I press the keyboard's action key (Send, Go, Search, Done): capture the field's text just before the action fires.
2. The field is cleared by the app (chat apps clear the field when I tap their own send button): if the field held text and becomes empty without my keyboard deleting it, capture the last known text.
3. The field loses focus (`onFinishInput`) while it still holds text: capture it.
4. Read text through `InputConnection` (`getExtractedText`, or text before and after the cursor, up to 5,000 characters). Keep a shadow copy of the field so rule 2 still has the text after it is cleared.
5. Deduplicate: the same text from the same app within 10 minutes is saved once.

**Extra data only my own keyboard can collect**

- Autocorrect log per entry: the word I actually typed and what it was corrected to (for example `recieve → receive`). This brings back the spelling mistakes that autocorrect would otherwise hide.
- Counts per entry: backspaces, swiped words, tapped words, time spent typing.

**Filters (on device, before upload)**

- At least 4 words (setting).
- English check: at least 70% of words found in the English dictionary (setting). Entries below that, such as mostly Tanglish ones, are counted locally but never uploaded. ML Kit's offline language ID may be used as a second signal.
- Skip text that is only a URL, an email address, numbers, an OTP or code-like text (heavy on symbols).

**Privacy: hard rules, covered by tests**

- Never capture or learn from password fields (all text, web, visible and number password variations), number or phone fields, or fields that set `IME_FLAG_NO_PERSONALIZED_LEARNING`.
- App denylist. Pre-select installed banking, UPI, wallet, authenticator and password-manager apps, and let me edit the list from installed apps. An optional allowlist mode captures only from chosen apps.
- Pause capture from the keyboard toolbar, a Quick Settings tile, or a timed pause (1 hour, until tomorrow). Show a clear indicator while capture is on.
- Store locally in Room first and upload with WorkManager when online. The app works fully offline.
- Keep raw entries forever. Nothing is deleted automatically; I delete entries myself from History.
- Firestore rules: only my signed-in user can read or write `users/{uid}/**`.
- Later option: client-side encryption, with the key shared only with the MCP server on my Mac.

## Companion app: English learning features

The launcher app that hosts the keyboard is also where I learn. Its core loop is **try to fix my own sentence first, then compare**, because trying first is what builds the skill.

| Screen | What it does |
| --- | --- |
| Home | Cards due today, streak, new corrections, errors per 100 words over the last 8 weeks (small chart), and today's focus area (my most frequent error tag this week). |
| Review | One card at a time: my original text, a box to type my own fix (using this keyboard), then reveal the minimal fix with diff highlights, the natural version, error tags and a short explanation. I rate myself: Missed / Partly / Got it. |
| History | Every captured entry with filters for app, date, status (pending, corrected, skipped) and error tag; search; swipe to delete; "don't correct" option. |
| Entry detail | Original vs corrections as a diff, explanations, star, delete, re-run correction, "save phrase to phrasebook". |
| Insights | Error tags over time, errors per 100 words by week, most repeated mistakes, most misspelled words (from the autocorrect log), unique words used per week, stats per app. |
| Phrasebook | Natural phrases I saved from corrections, reviewed with spaced repetition. |
| Practice (phase 6) | Short drills generated from my recurring mistakes, for example fill-in-the-article. |
| Weekly report (phase 6) | An LLM-written summary of the week: what improved, the top 3 patterns to work on, with examples from my own messages. |
| Settings | Keyboard settings, capture rules, denylist and allowlist, filters, sync status, learned words editor, export to JSON/CSV, clear data, sign-in. |

**Spaced repetition**

- Use FSRS (or SM-2 if simpler) with a daily limit of 10 new cards (setting).
- Card types: sentence (from a corrected entry with at least one major error), spelling (a word I misspell repeatedly, from the autocorrect log), phrase (phrasebook) and drill.
- An entry with no errors makes no card but counts toward the stats.

**Extras**

- Daily reminder notification at a time I choose, showing the due count.
- Home screen widget: "phrase of the day" from my phrasebook or a recent natural correction, plus the due count.
- Onboarding: enable the keyboard, pick it as default, sign in, review the default denylist.

## Firestore data model

Everything lives under one user, `users/{uid}`. The Android app and the Mac tracker sign in with Firebase Auth (Google). The MCP server uses the Admin SDK with a service-account key stored only on my Mac.

| Collection | Key fields |
| --- | --- |
| `entries/{entryId}` | `text`, `source` (android, mac), `appId`, `appName`, `device`, `createdAt`, `wordCount`, `englishScore`, `hash` (for dedupe), `status` (pending, processing, corrected, skipped, error), `lease` {`by`, `until`}, `typingStats` {`backspaces`, `swipedWords`, `durationMs`}, `autocorrections` \[{`typed`, `corrected`}\], `captureMethod` (field-read, reconstructed), `correction` (below) |
| `entries.correction` | `minimal`, `natural`, `tags[]`, `issues[]` {`original`, `fix`, `tag`, `severity` (major, minor, style), `why`}, `score` (0–100), `model`, `promptVersion`, `correctedAt` |
| `cards/{cardId}` | `type` (sentence, spelling, phrase, drill), `entryId`?, `front`, `back`, `tags[]`, `srs` {`due`, `stability`, `difficulty`, `reps`, `lapses`, `lastReviewedAt`}, `createdAt` |
| `reviews/{reviewId}` | `cardId`, `rating`, `myAttempt`, `reviewedAt` (log for stats and algorithm tuning) |
| `stats/{yyyy-mm-dd}` | `entries`, `words`, `errorsByTag` {tag: count}, `errorsPer100Words`, `reviewsDone` (updated with `FieldValue.increment`) |
| `phrases/{phraseId}` | `text`, `fromEntryId`, `note`, `createdAt` (linked to a phrase card) |
| `drills/{drillId}` | `tag`, `prompt`, `answer`, `explanation`, `createdAt` |
| `reports/{weekStart}` | `markdown`, `focusTags[]`, `createdAt` |
| `lexicon/{chunkId}` | Backup chunks of the personal dictionary and n-grams |
| `settings/app` | Synced settings: filters, denylist |

**Indexes:** `entries` on `status` + `createdAt`, `entries` on `tags` (array) + `createdAt`, `cards` on `srs.due`.

**Security rules:** `allow read, write: if request.auth.uid == uid` on `users/{uid}/{document=**}`. Nothing else is readable.

## MCP server and local LLM correction flow

A TypeScript MCP server on my Mac gives the local DeepSeek model tools to fetch pending entries and save structured corrections to Firestore. The server validates everything the model writes, so a bad output can never corrupt the data.

**Setup**

- TypeScript on Node 22+ (Bun is fine if fully compatible), with the official `@modelcontextprotocol/sdk`, `firebase-admin` and `zod`.
- stdio transport by default, plus optional Streamable HTTP on `localhost` for hosts that need it.
- Config through environment variables: service-account key path, Firebase project ID, batch size, lease minutes.
- MCP client: any MCP-capable host running DeepSeek (for example LM Studio). Document the host config in the README.
- Also ship a headless `runner` CLI that uses the same core library: it fetches pending entries, calls an OpenAI-compatible local endpoint (Ollama or LM Studio) with JSON output, and saves the results. A `launchd` job can run it nightly when no chat host is open.

**Tools**

| Tool | Purpose |
| --- | --- |
| `get_pending_entries(limit = 10, source?)` | Returns pending entries (`id`, `text`, `appName`, `createdAt`, `autocorrections`) and leases them for 15 minutes so they are not processed twice. |
| `save_correction(entryId, minimal, natural, issues[], score)` | Validates against the schema and tag list. Writes the correction, sets the status to corrected, creates a sentence card if there is a major issue, creates spelling cards from repeated misspellings, and increments the daily stats. Invalid input returns a clear error so the model can retry. |
| `skip_entry(entryId, reason)` | For text that is not English, is nonsense, or should not be corrected. |
| `get_error_profile(days = 30)` | Counts by tag, the most repeated mistakes, and the trend. Used for drills and reports. |
| `search_entries(tag?, from?, to?, limit)` | Look up past entries with their corrections. |
| `save_drills(drills[])` | Saves practice drills (phase 6). |
| `save_weekly_report(weekStart, markdown, focusTags[])` | Saves the weekly report (phase 6). |

**Resources and prompts**

- Resource `taxonomy`: the fixed error-tag list with definitions and examples, from `shared/taxonomy.json`.
- Prompts: `correct_pending_batch`, `generate_drills`, `weekly_report`. Each is a full instruction the host can run with one click.

**Error tags (fixed list)**

spelling, article, preposition, verb-tense, subject-verb-agreement, plural-singular, word-order, word-choice, missing-word, extra-word, punctuation, capitalization, run-on, indian-english (for example "do the needful", "revert back", "prepone"), tone.

**Correction rules given to the model**

1. Keep my meaning and register: a casual chat stays casual, a work message stays professional.
2. `minimal` changes only real errors. `natural` is how a fluent speaker would write the same message in the same context.
3. Never "fix" names, Tanglish words, code, product terms or emoji.
4. Mark lowercase and missing full stops in casual chat as `style`, never `major`.
5. Each issue gives the original span, the fix, one tag, a severity and a `why` of one sentence or less, in simple English.
6. If there are no errors, return an empty `issues` list and set `natural` only when it is clearly better.

**Model notes:** DeepSeek reasoning models print their thinking first. Strip it, parse only the final JSON, and retry up to 2 times when validation fails. Store `model` and `promptVersion` with every correction.

## Mac keystroke tracker (Swift)

A small native Swift menu-bar app watches keystrokes only to know **when** I send something. It then reads the finished text from the focused field through the Accessibility API, so entries are clean messages, not raw keystroke logs.

**App basics**

- Swift 6 and SwiftUI `MenuBarExtra`, macOS 14 or later, launch at login via `SMAppService`.
- Onboarding that explains and requests the **Input Monitoring** and **Accessibility** permissions, and shows clearly if either is missing.
- Firebase Apple SDK (Auth with Google sign-in, Firestore with offline persistence), same user as Android.

**Capture logic**

1. A listen-only `CGEventTap` on key-down events tracks typing activity.
2. Commit triggers: Return or Enter (also Cmd+Enter and Shift+Enter in apps where that sends), focus moving to another field, switching apps, and 20 seconds idle after typing.
3. On a trigger, read the focused element's `AXValue` through `AXUIElement`. For Return, read it inside the tap callback before the app handles the key, because chat apps clear the field right after. Test this in Slack, Teams, WhatsApp desktop, Gmail in Chrome and Safari.
4. Fallback when `AXValue` is unavailable (some Electron and web fields): rebuild the text from a keystroke buffer, handling backspace, Option+Backspace and Cmd+Backspace. Reset the buffer on mouse clicks, arrow keys and Cmd+A, and mark the entry `captureMethod: reconstructed`.
5. Apply the same filters as Android (minimum words, English ratio, URL/OTP/code skip, dedupe). Put them in a shared rules file plus the same word list.

**Privacy**

- Skip secure text fields (`AXSecureTextField`) and anything typed while macOS secure input is on (`IsSecureEventInputEnabled()`).
- Bundle-ID denylist with defaults: password managers, Keychain Access, Terminal, iTerm, Xcode, VS Code, JetBrains IDEs (mostly code, not English). Editable in settings.
- Skip browser address bars (detect by AX role or subrole, plus a URL check).
- Never write a raw keystroke stream to disk. Keep only committed entries, in a local SQLite queue (GRDB or SwiftData) until synced.

**Menu-bar menu**

- Status: capturing, paused, or missing permission.
- Pause for 1 hour, until tomorrow, or until resumed.
- Today's count, and the last 10 entries with delete.
- Settings: denylist, filters, account.
- "Correct now": runs the MCP `runner` CLI (optional, if it is installed).

## Tech stack and project structure

One monorepo with three apps and a shared folder for the rules all three must agree on. Use the latest stable version of everything.

```
echo/
  android/
    app/        companion app UI (Jetpack Compose)
    ime/        InputMethodService, keyboard views, toolbar, panels
    engine/     pure Kotlin: dictionary, n-grams, prediction, autocorrect, gesture decoder
    capture/    entry detection, filters, privacy rules
    data/       Room, DataStore, Firestore sync (WorkManager)
    designsystem/  theme, tokens, shared components
  mcp/
    core/       Firestore access, schemas (zod), taxonomy
    server/     MCP server (tools, resources, prompts)
    runner/     headless batch CLI + launchd plist
  mac/          Swift menu-bar tracker (Xcode project)
  shared/
    taxonomy.json      error tags, definitions, examples
    capture-rules.json min words, English ratio, skip patterns, default denylists
    wordlist/          English word list used by Android and Mac filters
```

| Part | Stack |
| --- | --- |
| Android | Kotlin, minSdk 29, latest targetSdk. Keyboard drawn in a custom Canvas `View` for latency; Compose for the companion app and settings. Hilt, Coroutines and Flow, Room, DataStore, WorkManager, Firebase BoM (Auth, Firestore), ML Kit Language ID (optional). |
| MCP | TypeScript, Node 22+, `@modelcontextprotocol/sdk`, `firebase-admin`, `zod`, Vitest. |
| Mac | Swift 6, SwiftUI, Firebase Apple SDK, GRDB or SwiftData, ApplicationServices (AX and CGEvent). |

**Design:** create a new design language for this app, not one of my existing apps. Cover the keyboard (key shapes, typography, press animation, haptic feel, light and dark) and the companion app. Make it feel calm and focused, with diff highlights that are easy to read.

## Build phases and acceptance criteria

Build in 7 phases and stop for my approval after phase 0. Every phase ends with an app that builds, runs and passes its tests.

| Phase | Scope | Done when |
| --- | --- | --- |
| 0. Design | Design the UI yourself: a design language plus static high-fidelity screens. No clickable prototype needed. Screens: keyboard (light and dark, swipe trail, suggestion strip, toolbar), Home, Review, Entry detail, Insights. | I approve the design. |
| 1. Keyboard | Everything in "Core typing features" and "On-device learning". Settings screens. | I can use it as my only keyboard for a week. Key press under 16 ms. Swipe top-1 accuracy of 85% or more on a test set of 500 common words. A new word appears in suggestions after 2 uses. Password fields are never learned (test). |
| 2. Capture and sync | Entry rules, filters, denylist, pause, Quick Settings tile, Room queue, Firestore sync, sign-in. | A message sent in WhatsApp, Slack and Gmail is captured exactly once. Banking apps and password fields are never captured (tests with a fake `InputConnection`). Mostly-Tanglish messages are not uploaded. Works offline and syncs later. |
| 3. MCP server and runner | Tools, resources, prompts, schema validation, leases, runner CLI, README with host setup. | DeepSeek through an MCP host corrects 10 pending entries end to end. Invalid output is rejected with a useful error. Two parallel runs never process the same entry. |
| 4. Learning app | Home, Review with FSRS, History, Entry detail, Insights, Phrasebook, reminder, widget. | A corrected entry becomes a card, appears on its due date, and my rating changes its next due date. Insights match the stats documents. |
| 5. Mac tracker | Menu-bar app, permissions onboarding, capture, filters, denylist, sync. | Messages sent from Slack, Teams and Chrome are captured once. Secure fields and denylisted apps are never captured. |
| 6. Extras | Practice drills, weekly report, spelling cards from the autocorrect log. | Drills target my top 3 error tags, and a weekly report appears every Monday. |

**Tests that must exist:** unit tests for the engine (prediction, autocorrect, gesture decoding), capture rules and privacy rules on Android; schema and lease tests for MCP; filter tests shared between Android and Mac using the same fixtures.

## Notes for the builder

- You own the UI design. Static screen designs for approval are enough; do not build a clickable prototype.
- Privacy rules are hard requirements, not nice-to-haves. When in doubt, do not capture.
- The only network endpoint allowed is Firebase. Ask me before adding any other service or any cloud LLM.
- Ask me before changing the data model or the error-tag list, because all three apps depend on them.
- Adapt open-source keyboard code (AOSP LatinIME, FlorisBoard, HeliBoard) where it helps, and keep its license notices. No closed-source gesture or prediction libraries.
- Release builds are signed with my own key and installed through my Parcel updater, so keep versioning clean (semantic version plus an increasing version code).
- Check the current docs for Android IME APIs, Firebase, MCP SDK and macOS Accessibility before coding. Do not rely on memory for API details.

**Open questions for me**

- [ ] Default minimum words per entry: 4 is proposed.
