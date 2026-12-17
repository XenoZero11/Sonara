#!/usr/bin/env bash
# Task 10 gate: Now Playing ViewModel + pure formatting, on the JVM.
#
# What it proves:
#  1. `:app:compileDebugKotlin` — NowPlayingViewModel, NowPlayingScreen and the
#     components (artwork, ambient background, seek bar, controls, volume,
#     like/dislike, queue sheet, overflow menu) compile into the app.
#  2. `:app:testDebugUnitTest --tests 'com.ytmusic.remote.presentation.nowplaying.*'`
#     runs the real tests against fake transport/engine/service launcher:
#       - NowPlayingViewModelTest: play/pause/next/previous map to commands and
#         local player calls; WS snapshot + queue map to UI state; empty
#         snapshot yields a safe placeholder; seek clamps, moves the local
#         player and sends Seek on release; volume clamps and sends on release;
#         shuffle/mute toggle against server state; repeat cycles
#         NONE -> ALL -> ONE -> NONE; like/dislike/radio use current videoId;
#         queue row taps send PlayTrack(videoId, index); offline commands
#         surface a dismissible error cleared by the next success.
#       - FormatPositionTest: elapsed/total labels.
#
# What it does NOT prove: Compose rendering and the Android foreground service
# (PlaybackServiceLauncher) need a device; the Hilt graph is checked separately
# with `:app:hiltJavaCompileDebug`.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.presentation.nowplaying.*' \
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

check com.ytmusic.remote.presentation.nowplaying.NowPlayingViewModelTest 19
check com.ytmusic.remote.presentation.nowplaying.FormatPositionTest 2

echo "PASS: now playing green — command mapping, seek/volume mirroring, queue and offline errors"
