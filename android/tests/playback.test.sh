#!/usr/bin/env bash
# Task 8 gate: the playback core, on the JVM.
#
# What it proves:
#  1. `:app:compileDebugKotlin` — the playback package (ExoPlayerWrapper,
#     PlaybackService, MediaSessionManager, AudioFocusManager,
#     NotificationManager) and the StreamSource contract compile into the app.
#  2. `:app:testDebugUnitTest` runs the real JVM tests:
#       - AudioFocusManagerTest: gain request, LOSS / LOSS_TRANSIENT pause
#         requests, CAN_DUCK ducking, GAIN restore, abandon on release.
#       - ExoPlayerWrapperTest: play forwards url + userAgent, state mirroring,
#         pause/resume/seek/volume clamping, release resets to IDLE.
#       - MediaSessionManagerTest: onPlay/Pause/SeekTo/Next/Previous and
#         rating -> Like/Dislike commands, negative seek clamp, no-track guard.
#       - NotificationManagerTest: title/artist/placeholder, prev / play-pause /
#         next action order, progress clamping, artwork pass-through.
#       - PlaybackRepositoryTest / PlaybackUseCasesTest: the stream response's
#         `userAgent` survives into StreamSource (googlevideo 403s without it).
#
# What it does NOT prove: constructing ExoPlayer, building a real Notification
# or starting the foreground service — those need an Android runtime.
# `PlaybackServiceTest` (androidTest) is written for completeness but is not
# executed here (no device/emulator). Hilt graph wiring is checked separately by
# `:app:hiltJavaCompileDebug`, and `:app:compileDebugAndroidTestKotlin` proves
# the instrumented test at least compiles.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.playback.*' \
  --tests 'com.ytmusic.remote.data.repository.PlaybackRepositoryTest' \
  --tests 'com.ytmusic.remote.domain.usecase.PlaybackUseCasesTest' \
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

check com.ytmusic.remote.playback.AudioFocusManagerTest 7
check com.ytmusic.remote.playback.ExoPlayerWrapperTest 10
check com.ytmusic.remote.playback.MediaSessionManagerTest 11
check com.ytmusic.remote.playback.NotificationManagerTest 10
check com.ytmusic.remote.data.repository.PlaybackRepositoryTest 10
check com.ytmusic.remote.domain.usecase.PlaybackUseCasesTest 5

echo "PASS: playback core green — audio focus, engine wrapper, media session, notification and stream userAgent"
