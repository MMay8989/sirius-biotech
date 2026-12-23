#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

APK="$ROOT/composeApp/build/outputs/apk/debug/composeApp-debug.apk"

CMD_EXE="/mnt/c/Windows/System32/cmd.exe"
WIN_JDK="${WIN_JDK:-C:\\Users\\denne\\.jdks\\jbr-21.0.11}"
WIN_SDK="${WIN_SDK:-C:\\Users\\denne\\AppData\\Local\\Android\\Sdk}"

if [ -x "$CMD_EXE" ] && command -v wslpath >/dev/null 2>&1; then
  if [ ! -f "$ROOT/local.properties" ]; then
    ESCAPED_SDK="$(printf '%s' "$WIN_SDK" | sed 's/\\/\\\\/g; s/:/\\:/g')"
    printf 'sdk.dir=%s\n' "$ESCAPED_SDK" > "$ROOT/local.properties"
  fi
  WIN_ROOT="$(wslpath -w "$ROOT")"
  "$CMD_EXE" /c "set JAVA_HOME=$WIN_JDK&& set ANDROID_HOME=$WIN_SDK&& cd /d $WIN_ROOT&& gradlew.bat :composeApp:assembleDebug --console=plain --no-daemon"
else
  if [ -z "${JAVA_HOME:-}" ]; then
    echo "JAVA_HOME is not set. Use JDK 21 and a Linux Android SDK, or run this script from WSL with Windows JDK/SDK."
    exit 1
  fi
  ./gradlew :composeApp:assembleDebug --console=plain --no-daemon
fi

ls -lh "$APK"
