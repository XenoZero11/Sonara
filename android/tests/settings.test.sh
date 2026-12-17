#!/usr/bin/env bash
# Task 13 gate: settings logic (server URL override, connection status, clear
# cache, logout, about).
#
# What it proves:
#  1. `:app:compileDebugKotlin` -- SettingsScreen and SettingsViewModel compile
#     into the app.
#  2. `:app:testDebugUnitTest --tests ...` runs the real tests:
#       - SettingsViewModelTest: saved server/room/version/socket state shown,
#         connection label follows the socket (Connecting/Reconnecting/...),
#         bare host normalized + saved + reconnect with saved room, https
#         origin kept, invalid URL rejected before saving, saving without a
#         room refuses to reconnect, editing clears errors, clear cache empties
#         tracks/playlists/history, logout clears the session + disconnects and
#         flags once, dismissal of error/message.
#       - PairingPayloadParserTest: parseManual still behaves identically after
#         the normalizeServerUrl extraction.
#
# What it does NOT prove: Compose rendering (device needed); Hilt graph checked
# separately with `:app:hiltJavaCompileDebug`.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.presentation.settings.*' \
  --tests 'com.ytmusic.remote.presentation.pairing.PairingPayloadParserTest' \
  --console=plain "$@"

check() {
  local report="app/build/test-results/testDebugUnitTest/TEST-$1.xml"
  [ -f "$report" ] || { echo "FAIL: no test report at $report" >&2; exit 1; }
  local tests failures errors
  tests=$(grep -o 'tests="[0-9]*"' "$report" | head -1 | grep -o '[0-9]*')
  failures=$(grep -o 'failures="[0-9]*"' "$report" | head -1 | grep -o '[0-9]*')
  errors=$(grep -o 'errors="[0-9]*"' "$report" | head -1 | grep -o '[0-9]*')
  [ "$tests" -ge "$2" ] || { echo "FAIL: only $tests tests ran in $1 (want >= $2)" >&2; exit 1; }
  [ "$failures" -eq 0 ] || { echo "FAIL: $failures tests failed in $1" >&2; exit 1; }
  [ "$errors" -eq 0 ] || { echo "FAIL: $errors tests errored in $1" >&2; exit 1; }
  echo "  $1: $tests green"
}

check com.ytmusic.remote.presentation.settings.SettingsViewModelTest 10
check com.ytmusic.remote.presentation.pairing.PairingPayloadParserTest 12

echo "PASS: settings green -- server URL override, connection status, cache clearing and logout"
