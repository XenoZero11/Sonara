#!/usr/bin/env bash
# Task 14 gate: navigation decisions and theme defaults.
#
# What it proves:
#  1. `:app:compileDebugKotlin` -- NavigationGraph (AppNavHost + all six
#     destinations + bottom bar), YTMusicTheme and MainActivity compile.
#  2. `:app:testDebugUnitTest --tests ...` runs the real JVM tests:
#       - NavigationTest (11): all six routes declared, pairing start
#         destination, connect -> nowplaying only when Connected, logout ->
#         pairing, auto-connect requires server+room, playlist detail route
#         round-trips including escaped ids, bottom bar visibility and selected
#         tab (playlist detail keeps Library highlighted).
#       - YTMusicThemeTest (3): brand red #FF0000 and dark surface #121212,
#         dark is the default, dynamic color gated on Android 12 (API 31).
#
# What it does NOT prove: the plan's `launchFragment<MainActivity>()` test on a
# real NavController needs an instrumented device (or Robolectric, which is not
# in the catalog); Compose rendering, Hilt injection into MainActivity and the
# manifest launcher entry are verified by `:app:assembleDebug` instead.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.navigation.*' \
  --tests 'com.ytmusic.remote.presentation.common.*' \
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

check com.ytmusic.remote.navigation.NavigationTest 11
check com.ytmusic.remote.presentation.common.YTMusicThemeTest 3

echo "PASS: navigation and theme green -- six routes, routing rules, dark YT Music brand theme"
