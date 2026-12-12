#!/usr/bin/env bash
# Project-scoped debug build. No sudo; never uses a production signing key.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-$PWD/.tools/android-sdk}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$PWD/.gradle-user-home}"
mkdir -p .tools
if [[ ! -f .tools/debug.keystore ]]; then
  keytool -genkeypair -keystore .tools/debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -dname "CN=Android Debug,O=Android,C=US" \
    -keyalg RSA -keysize 2048 -validity 10000
fi
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
python3 tools/verify_security.py
