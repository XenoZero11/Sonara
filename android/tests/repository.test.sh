#!/usr/bin/env bash
# Task 5 gate: the four repositories' real behaviour, on the JVM.
#
# What it proves:
#  1. `:app:compileDebugKotlin` — the repositories compile into the app graph.
#  2. `:app:compileDebugUnitTestKotlin` runs implicitly with the test task below;
#     a repository signature that drifts from the callers breaks there.
#  3. The repository tests drive hand-rolled fakes, so success paths, cache
#     writes, offline fallbacks and wire arguments are all executed for real.
#
# What it does NOT prove: the DAO SQL. Room needs an Android runtime, so the
# fakes stand in for the DAOs here; that limit is stated, not hidden.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.data.repository.*' \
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

check com.ytmusic.remote.data.repository.SearchRepositoryTest 10
check com.ytmusic.remote.data.repository.LibraryRepositoryTest 11
check com.ytmusic.remote.data.repository.PlaylistRepositoryTest 14
check com.ytmusic.remote.data.repository.PlaybackRepositoryTest 9

echo "PASS: 4 repositories green — cache-on-success, offline fallback, wire arguments"
