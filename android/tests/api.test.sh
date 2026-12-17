#!/usr/bin/env bash
# Task 3 gate: the REST surface must match the contract on the wire, not just
# compile. The plan asked for a `TODO()` compile check, which would pass with
# every path wrong; this drives the real Retrofit interface against MockWebServer
# and asserts paths, query parameters, verbs, JSON bodies and error codes.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.data.api.YTMusicApiTest' \
  --console=plain "$@"

report=app/build/test-results/testDebugUnitTest/TEST-com.ytmusic.remote.data.api.YTMusicApiTest.xml
[ -f "$report" ] || { echo "FAIL: no test report at $report" >&2; exit 1; }
# Gradle can report success from a stale report, so read the counts rather than
# trusting the task outcome alone.
tests=$(grep -o 'tests="[0-9]*"' "$report" | head -1 | grep -o '[0-9]*')
failures=$(grep -o 'failures="[0-9]*"' "$report" | head -1 | grep -o '[0-9]*')
errors=$(grep -o 'errors="[0-9]*"' "$report" | head -1 | grep -o '[0-9]*')
[ "$tests" -ge 14 ] || { echo "FAIL: only $tests API tests ran" >&2; exit 1; }
[ "$failures" -eq 0 ] || { echo "FAIL: $failures API tests failed" >&2; exit 1; }
[ "$errors" -eq 0 ] || { echo "FAIL: $errors API tests errored" >&2; exit 1; }

echo "PASS: $tests API contract tests green (paths, queries, bodies, Cookie, error codes)"
