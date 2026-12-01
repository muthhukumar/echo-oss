# Android app template

A single-module Jetpack Compose app that already has the things every new Android project needs:
the right toolchain versions, version bumping on APK builds, release signing from a git-ignored
file, a Makefile, and a GitHub Actions release workflow that Parcel installs from.

Start from it with the `new-android-app` skill, or by hand:

```bash
rsync -a --exclude .git --exclude build --exclude .gradle --exclude .kotlin \
  --exclude '*.keystore' --exclude keystore.properties --exclude local.properties \
  ~/workspace/android-app-template/ ~/workspace/myapp/
cd ~/workspace/myapp
./scripts/rename.sh com.muthukumar.myapp "Myapp"
./scripts/make-keystore.sh myapp
make install          # builds and installs on the emulator
git init && git add -A && git commit -m "Initial commit"
```

## Requirements

- **A JDK**: `JAVA_HOME` is set in `~/.zshrc` to Android Studio's JBR and Gradle builds with it. If
  `JAVA_HOME` is ever unset, the Makefile falls back to Homebrew `openjdk@17`; `make check` prints
  which one it is using.
- **Android SDK**: `~/Library/Android/sdk` with platform `android-37.0` (the template compiles with
  `compileSdk = 37`).
- **Emulator**: driven through `~/workspace/scripts/emu` (`emu boot` starts it); see the `android-emulator` skill.

## Commands

| Command | What it does |
|---|---|
| `make install` | Debug build, installed on the emulator, **no version bump** |
| `make apk` | Debug APK without installing |
| `make release` | Signed release APK and bumps `version.properties` |
| `make releases` | Latest CI release runs and the newest GitHub Release |
| `make test` | Unit tests, no bump |
| `make check` | Prints the JDK/SDK/Gradle the build will use |
| `make emu` | Boots the shared emulator if it isn't running |

`-PnoBump` is what keeps debug builds from consuming version codes. **Any** `assemble*` / `bundle*` /
`package*` task without `-PnoBump` bumps — including `assembleDebug` — and it bumps at configuration
time, so a failed build still uses a version code. Publish by pushing to `main` (CI builds the release), not with `make release`.

## What is already wired

- **Versions**: Gradle 9.9.1, AGP 9.5.1, Kotlin 2.4.21, Compose BOM 2026.09.00, `compileSdk` 37,
  `minSdk` 26, `targetSdk` 36. Update `gradle/libs.versions.toml`, not the `build.gradle.kts` files.
- **Version bump**: `app/build.gradle.kts` reads `version.properties`, increments `versionCode` and
  `versionPatch` on any assemble/bundle/package task without `-PnoBump`, and writes it back. In CI, `VERSION_CODE` / `VERSION_NAME` from `release-apk.yml` override it.
- **Signing**: `keystore.properties` (git-ignored) holds `storeFile`, `storePassword`, `keyAlias`,
  `keyPassword`. `keystore.properties.example` shows the shape; `scripts/make-keystore.sh` creates it.
- **Publishing**: `.github/workflows/release-apk.yml` builds a signed APK on every push to `main` and
  attaches it (plus `.sha256`) to a GitHub Release; **Parcel** installs it on the phone. One-time
  setup: the four `RELEASE_*` secrets from the app's keystore (the `publish-apk` skill does it; the
  full guide is `~/workspace/apps/parcel/REPO_SETUP.md`). Once an app ships from CI, don't publish
  local builds: their versionCode is lower.
- **Design tokens**: `ui/theme/Theme.kt` is the Northstar language in its **Geist palette**
  (near-black ground, monochrome accent, blue focus/info, amber priority), dark by default. Copy in
  `~/workspace/design-language/canvas/source/Cairn.kt` instead when the product is spatial or
  writing-led. Change only the accent, the mark and the app name; keep the light scheme as a real
  second mode.
- **Fonts**: Geist and Geist Mono variable fonts are in `res/font/`; `AppFonts.Sans` is applied to
  every Material text style. The activity forces light system-bar icons because the app is dark-first.

## Renaming

`scripts/rename.sh <applicationId> "<App Name>"` moves the Kotlin sources and rewrites the package id
in Gradle files, the manifest and all Kotlin files. If you copy the template before renaming, the
`app/src/main/kotlin/com/example/app` tree moves with it.

The launcher icon is a placeholder monochrome circle (`res/drawable/ic_launcher_foreground.xml` and
`ic_launcher_monochrome.xml`). Replace both with the real mark from `design-language`.

## Structure

```
app/src/main/kotlin/com/example/app/
  MainActivity.kt          # edge-to-edge entry point
  ui/HomeScreen.kt         # one screen showing the tokens and a primary action
  ui/theme/Theme.kt        # design tokens (colour, type) and AppTheme
app/src/main/res/          # manifest resources, placeholder adaptive icon
gradle/libs.versions.toml  # all versions in one place
scripts/                   # rename.sh, make-keystore.sh
Makefile                   # install / apk / release / releases / test / emu
.github/workflows/         # release-apk.yml (push to main → GitHub Release)
```

## Never commit

`keystore.properties`, `*.keystore`, `*.jks`, `local.properties`, `build/`, `.gradle/` — all ignored.
Check with `git status --porcelain` before the first push (`ship` skill).
