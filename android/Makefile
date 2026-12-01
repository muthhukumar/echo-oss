# Use the shell's JAVA_HOME (Android Studio's JBR in ~/.zshrc); fall back to Homebrew's JDK 17.
JAVA_HOME ?= /opt/homebrew/opt/openjdk@17
export JAVA_HOME

.PHONY: check emu install apk release publish releases test

check:            ## Verify the toolchain (JDK, SDK, Gradle)
	@echo "JAVA_HOME=$(JAVA_HOME)"
	@"$(JAVA_HOME)/bin/java" -version 2>&1 | head -2
	@./gradlew --version | sed -n '1,12p'
	@echo "SDK: $$ANDROID_HOME $$ANDROID_SDK_ROOT"

emu:              ## Boot the shared emulator if it isn't running
	$(HOME)/workspace/scripts/emu boot

install:          ## Debug build installed on the emulator (no version bump)
	./gradlew :app:installDebug -PnoBump

apk:              ## Debug APK
	./gradlew :app:assembleDebug -PnoBump

release:          ## Signed release APK (bumps version.properties)
	./gradlew :app:assembleRelease

test:             ## Unit tests
	./gradlew test -PnoBump

publish:          ## Publishing is a push to main: CI builds, signs and makes a GitHub Release for Parcel
	@echo "Publish by pushing to main: .github/workflows/release-apk.yml builds, signs and releases it; Parcel installs it."
	@echo "First time: follow the publish-apk skill (workflow + 4 RELEASE_* secrets). Check with: make releases"
	@exit 1

releases:         ## Latest release runs and the newest GitHub Release
	gh run list --workflow release-apk.yml --limit 3
	gh release view --json tagName,publishedAt,assets -q '{tag: .tagName, at: .publishedAt, assets: [.assets[].name]}'
