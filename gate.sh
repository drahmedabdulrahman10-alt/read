#!/usr/bin/env bash
# Build gate: unit tests + debug APK. Usage: bash gate.sh [extra gradle tasks]
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
G=$(ls -d ~/.gradle/wrapper/dists/gradle-9.3.1-bin/*/gradle-9.3.1/bin/gradle | head -1)
"$G" --console=plain -q :app:testDebugUnitTest :app:assembleDebug "$@" > gate.log 2>&1
rc=$?
echo "EXIT=$rc"
grep -E "^e: |error:|FAILED|Test.*FAILED|BUILD FAILED|What went wrong" -A3 gate.log | head -60
exit $rc
