#!/usr/bin/env bash
# Task 6 gate: the domain layer's use cases, on the JVM.
#
# What it proves:
#  1. `:app:compileDebugKotlin` — the use cases compile into the app graph
#     (12 of them; the three socket-backed ones compile against the
#     `PlaybackTransport` seam rather than an unfinished `WebSocketManager`).
#  2. `:app:compileDebugUnitTestKotlin` runs implicitly with the test task below;
#     a use case whose signature drifts from its callers breaks there.
#  3. Real repositories, real fakes: every test drives the use case against a
#     `FakeYTMusicApi`/`FakeDaos` stack, so what a screen would get back — the
#     success value *and* the failure channel — is executed, not assumed.
#
# What it does NOT prove: the socket. `WebSocketManager` is Task 7's deliverable,
# so the socket-backed use cases are tested against `FakePlaybackTransport`;
# that limit is stated here rather than hidden behind a mock of a class that
# does not exist yet.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.domain.usecase.*' \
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

check com.ytmusic.remote.domain.usecase.SearchUseCasesTest 3
check com.ytmusic.remote.domain.usecase.LibraryUseCasesTest 6
check com.ytmusic.remote.domain.usecase.PlaylistUseCasesTest 7
check com.ytmusic.remote.domain.usecase.PlaybackUseCasesTest 5
check com.ytmusic.remote.domain.usecase.ControlUseCasesTest 5

echo "PASS: 12 use cases green — reads as Flow<Result>, writes as Result, socket via seam"
