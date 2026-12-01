#!/bin/zsh
# Builds Echo.app (the Mac tracker) into build/. `./build.sh install` also copies it to /Applications
# and relaunches it. Signs with the shared "Local Code Signing" certificate so the Accessibility and
# Input Monitoring grants survive rebuilds (create it once with
# ~/.claude/skills/install-mac-app/create-signing-cert.sh); otherwise signs ad-hoc.
#
# Needs mac/GoogleService-Info.plist (git-ignored), see .gitignore for the command that fetches it.
set -euo pipefail
cd "$(dirname "$0")"
BUNDLE_ID=com.muthukumar.echo.mac
GSI=GoogleService-Info.plist
[[ -f $GSI ]] || { echo "✗ $GSI is missing (see mac/.gitignore)"; exit 1; }

swift build -c release
APP=build/Echo.app
rm -rf $APP
mkdir -p $APP/Contents/MacOS $APP/Contents/Resources
cp .build/release/Echo $APP/Contents/MacOS/
cp Info.plist $APP/Contents/
REVERSED=$(/usr/libexec/PlistBuddy -c "Print :REVERSED_CLIENT_ID" $GSI)
/usr/libexec/PlistBuddy -c "Set :CFBundleURLTypes:0:CFBundleURLSchemes:0 $REVERSED" $APP/Contents/Info.plist
/usr/libexec/PlistBuddy -c "Set :CFBundleVersion $(git rev-list --count HEAD 2>/dev/null || echo 1)" $APP/Contents/Info.plist
cp $GSI ../shared/capture-rules.json ../shared/wordlist/en_words.txt $APP/Contents/Resources/
[[ -f Echo.icns ]] && cp Echo.icns $APP/Contents/Resources/ && /usr/libexec/PlistBuddy -c "Add :CFBundleIconFile string Echo" $APP/Contents/Info.plist

SIGN_ID="Local Code Signing"
IDENTITY="-"
if security find-identity -p codesigning 2>/dev/null | grep -q "\"$SIGN_ID\""; then
  IDENTITY="$SIGN_ID"
fi
codesign --force --sign "$IDENTITY" --identifier $BUNDLE_ID $APP
echo "✓ Built $APP (signed with: $([[ $IDENTITY == "-" ]] && echo ad-hoc || echo "$IDENTITY"))"

if [[ "${1:-}" == "install" ]]; then
  pkill -x Echo || true
  rm -rf /Applications/Echo.app
  cp -R $APP /Applications/
  open /Applications/Echo.app
fi
