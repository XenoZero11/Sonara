#!/usr/bin/env bash
# Task 11 gate: search logic (repository pagination/cache, use cases, ViewModel).
#
# What it proves:
#  1. `:app:compileDebugKotlin` — SearchViewModel, SearchScreen and
#     SearchResultItem compile into the app.
#  2. `:app:testDebugUnitTest --tests ...` runs the real tests:
#       - SearchRepositoryTest: server results cached, filter/limit/page
#         forwarded, cache fallback on page 1, later pages never replay cache
#         rows, LIKE wildcards treated as text.
#       - SearchUseCasesTest: Result channel preserved, cache success kept,
#         page forwarded.
#       - SearchViewModelTest: 300 ms debounce with only the final query sent,
#         blank query clears without a request, codegen error vs cached
#         fallback, history recorded and suggested, filter change re-runs page
#         1, tap sends PlayTrack + starts service, offline tap errors, 20-item
#         page enables load-more and appends page 2, short page stops
#         pagination, long-press loads playlists, add-to-playlist success and
#         failure, radio from context menu, dismissals.
#
# What it does NOT prove: Compose rendering / gestures (device needed); Hilt
# graph checked separately with `:app:hiltJavaCompileDebug`.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.presentation.search.*' \
  --tests 'com.ytmusic.remote.data.repository.SearchRepositoryTest' \
  --tests 'com.ytmusic.remote.domain.usecase.SearchUseCasesTest' \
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

check com.ytmusic.remote.presentation.search.SearchViewModelTest 22
check com.ytmusic.remote.data.repository.SearchRepositoryTest 12
check com.ytmusic.remote.domain.usecase.SearchUseCasesTest 4

echo "PASS: search green — debounce, pagination, cache fallback, history and play/context actions"
