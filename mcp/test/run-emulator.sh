#!/bin/sh
# Runs the whole suite against the Firestore emulator (firebase-tools needs Java 21+).
set -e
cd "$(dirname "$0")/.."
if ! java -version 2>&1 | grep -qE 'version "(2[1-9]|[3-9][0-9])'; then
  for jbr in "/Applications/Android Studio.app/Contents/jbr/Contents/Home" "$(/usr/libexec/java_home -v 21+ 2>/dev/null)"; do
    if [ -x "$jbr/bin/java" ]; then export JAVA_HOME="$jbr" PATH="$jbr/bin:$PATH"; break; fi
  done
fi
exec firebase emulators:exec --config ../firebase.json --project demo-echo --only firestore "npx vitest run $*"
