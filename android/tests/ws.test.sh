#!/usr/bin/env bash
# Task 7 gate: the control WebSocket layer, on the JVM.
#
# What it proves:
#  1. `:app:compileDebugKotlin` — the socket layer (messages, ControlWebSocket,
#     WebSocketManager) compiles into the app graph.
#  2. `:app:testDebugUnitTest --tests 'com.ytmusic.remote.data.ws.*'` executes
#     the real encoder, parser and manager against hand-built frames and a
#     fake WebSocket.Factory:
#       - WsCommandEncoderTest: every PlaybackCommand maps to the contract's
#         frame shape (bare commands send `{}`, never a top-level `command`).
#       - WsMessageParserTest: server STATE / PLAYBACK_UPDATE / QUEUE_UPDATE /
#         ERROR / PONG parse with the same Moshi DTOs REST uses; malformed and
#         unknown frames return null instead of throwing.
#       - WebSocketManagerTest: URL building, syncing/reconnect backoff
#         (1/2/4/8/16/30s, reset on open), REQUEST_STATE on open, wholesale
#         playback deltas, independent queue patches, EXTENSION_OFFLINE hint,
#         send while disconnected, server close acknowledgement and disconnect.
#
# What it does NOT prove: a live server or Android runtime (Hilt graph wiring
# is checked by `:app:hiltJavaCompileDebug`; real network I/O is exercised by
# the instrumented suite once a device is available).
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.data.ws.*' \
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

check com.ytmusic.remote.data.ws.WsCommandEncoderTest 13
check com.ytmusic.remote.data.ws.WsMessageParserTest 9
check com.ytmusic.remote.data.ws.WebSocketManagerTest 20

echo "PASS: WebSocket layer green — framing, parser, reconnect and state mapping"
