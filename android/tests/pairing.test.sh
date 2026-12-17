#!/usr/bin/env bash
# Task 9 gate: pairing logic (QR/manual parsing + ViewModel), on the JVM.
#
# What it proves:
#  1. `:app:compileDebugKotlin` — PairingPayloadParser, PairingViewModel,
#     PairingScreen and QRCodeScanner compile into the app.
#  2. `:app:testDebugUnitTest --tests 'com.ytmusic.remote.presentation.pairing.*'`
#     runs the real tests:
#       - PairingPayloadParserTest: `http://<ip>:8765/#room=ytm_xxxxxx` parses
#         to origin + room; origin-only base URL; whitespace/extra fragment
#         params tolerated; rooms the server would 1008-close are rejected;
#         non-http URLs rejected; manual host/port/default-port rules and
#         https scheme preservation.
#       - PairingViewModelTest: QR scan saves serverUrl + roomId to
#         PreferencesManager and calls connect(baseUrl, roomId); invalid input
#         saves/connects nothing and surfaces an error; manual connect
#         normalizes; saved pairing prefills the form; connection state mirrors
#         the socket so Connected can navigate.
#
# What it does NOT prove: the zxing camera scanner UI and pairing screen
# rendering need an Android runtime/device; the Hilt graph is checked separately
# with `:app:hiltJavaCompileDebug`.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.presentation.pairing.*' \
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

check com.ytmusic.remote.presentation.pairing.PairingPayloadParserTest 12
check com.ytmusic.remote.presentation.pairing.PairingViewModelTest 8

echo "PASS: pairing flow green — QR/manual parsing, save-then-connect and connection state"
