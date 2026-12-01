# Echo design — Margin

**Status:** Phase 0 approved 2026-11-26. Direction **01 Margin** was chosen over 02 Tide and 03 Transcript.
All three are kept in `directions/` for reference.

**The idea:** a keyboard that feels like a patient teacher writing in the margin of your own letters.

## Language

The spec asked for a design language made for Echo, not one of the existing ones (Northstar, Cairn,
Waymark and the others), so Margin lives in this project.

- **Grounds:** deep navy `#0F1420` in dark (the default) and warm paper `#F6F3EC` in light. Light is its
  own palette, not an inversion of dark.
- **One accent, crimson red pen:** `#E0505B` dark / `#B42535` light. Used for primary actions, the
  keyboard action key, the swipe trail, the capture dot, the latest bar in a chart and deletions.
- **Diff colours:** deleted text is crimson, struck through on a crimson tint. Inserted text is green
  (`#6FBF99` / `#2E8360`) with a 1.5 px underline on a green tint. The diff never uses colour alone:
  deletions are struck through and insertions are underlined.
- **Severity:** major uses a crimson dot, minor an amber dot, style a hollow ring.
- **Type:** serif (Source Serif 4, OFL, bundled) for your own sentences, corrections and headings;
  Inter for the interface and key labels; JetBrains Mono for figures, tags and stats.
- **Surfaces:** hairlines and spacing instead of cards and shadows.
- **Tokens:** `tokens.css`. The Android `designsystem` module maps them 1:1.

## Keyboard

- Keys have 8 px corners and a 1 px bottom edge. Modifier keys use a darker tone, and the action key is
  filled crimson. The top row shows number hints.
- **Press:** the key switches to the modifier tone immediately (0 ms) and the preview bubble rises in
  120 ms. Haptic is a light `EFFECT_TICK` with adjustable strength.
- **Swipe trail:** crimson. It tapers from thin and faint at the start to 6 px and solid at the finger,
  with a dot under the finger.
- **Strip:** three slots with the best guess in the middle, in bold. While typing, the strip shows a
  toolbar button (with the capture dot) on the left and voice input on the right. When the field is
  empty it shows the full toolbar: clipboard, emoji, the "Capturing" pill, one-handed mode, settings and
  voice input.

## Motion

Quiet and quick: things ease in from a short distance and get out of the way. Tokens live in
`tokens.css` (`--dur-*`, `--ease*`) and `designsystem/Motion.kt`. **Every animation goes through
`Motion`**: no raw `tween(…)`, duration or easing in a screen, and no default Compose/Navigation
transitions (Navigation's default is a 700 ms linear crossfade, which is what made the app feel slow).

| What | How |
|---|---|
| Push / close a screen (Settings, Entry, Report, Review…) | `Motion.push/pushExit/pop/popExit`: opaque cards, no fade. The new screen slides in over the old from the right edge; the old drifts 25% left underneath. Closing is the exact reverse (the closing screen slides off right, on top). 300 ms on `--ease`. Wrap every pushed screen in `StackCard` (opaque, takes all touches) |
| Tab bar | Fixed under the screens; never animated or resized. Tab screens use `TabPage` (see-through strip over the bar); pushed screens cover it and reveal it when they close |
| Switch tabs | `Motion.tabEnter/tabExit`: fade through, no movement |
| Next step in a flow (review card, try → compare) | `AnimatedContent` with `Motion.advance`, `contentKey` per step. No animation from the loading state: the first card arrives with the screen. Never change a screen's content while it is closing |
| Loading → empty → content | `AnimatedContent` with `Motion.swap` (crossfade) |
| Row or hint appearing | `AnimatedVisibility(enter = Motion.appear(), exit = Motion.disappear())` |
| Small glyph (clear ✕, badge) | `Motion.glyphIn/glyphOut` |
| Selected colour (tabs, chips, segments) | `animatedColor(…)`, 120 ms |
| Custom button or tappable card | `Modifier.pressScale(interaction)` + the same interaction in `clickable` |
| Lazy list rows | `Modifier.animateItem(Motion.item(), Motion.itemPlacement, Motion.item())` on every keyed item |
| Progress and values that follow input | `Motion.spring()` (no bounce) |
| Charts | bars rise once on data change, `Motion.SLOW` |
| Keyboard keys | none: press is 0 ms. Panels (emoji, clipboard) fade in over `Motion.FAST` |

Never cross-fade two screens: both are visible at half strength and their text overlaps (this was
the "weird closing" bug). Exits are ~30% faster than enters, except screen stack motion, which is
symmetric so a close is the exact reverse of the open. No bounce, no idle loops. With "Remove animations" on,
`reducedMotion()` drops movement and keeps only fades.

## Screen structure

The app has a bottom tab bar with four tabs. Settings is opened from Home.

| Screen | Primary action |
|---|---|
| Home | Start review ("7 cards due") |
| Review | Try your own fix, then compare, then rate yourself: Missed / Partly / Got it |
| History → Entry detail | Save phrase / re-run / delete |
| Insights | Read only, with a range switch (8 weeks / 6 months / all) |

Phrasebook opens from History and Entry detail. Practice and the weekly report come in phase 6.

## Files

- `directions/01-margin.html` is the approved design: eight static screens plus the language spec.
- `src/build.mjs` generates all three directions. Run `node design/src/build.mjs`.
- `tokens.css` holds the approved tokens.
