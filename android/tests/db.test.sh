#!/usr/bin/env bash
# Task 4 gate: Room codegen + entity↔domain mapping.
# Two things must hold, and neither is provable by a plain compile alone:
#  1. Room must accept the schema (KSP fails the build on a bad query, a missing
#     index, or an entity/column type mismatch), so `compileDebugKotlin` covers it.
#  2. A cached row must survive the trip to the domain object and back unchanged,
#     otherwise an offline cache hit shows blank fields.
# The DAO SQL is NOT executed here: Room needs an Android runtime, and there is no
# emulator/Robolectric on this machine. That limit is stated, not hidden.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

# Room writes the exported schema JSON; its presence proves the processor ran
# over our entities rather than silently generating nothing.
schema=$(ls app/schemas/com.ytmusic.remote.data.db.AppDatabase/*.json 2>/dev/null | head -1 || true)
[ -n "$schema" ] || { echo "FAIL: Room exported no schema JSON" >&2; exit 1; }
for table in tracks playlists search_history; do
  grep -q "\"tableName\": \"$table\"" "$schema" || {
    echo "FAIL: schema has no $table table" >&2; exit 1; }
done

# The schema existing is not the same as the app being able to inject it: a
# module installed into the wrong component leaves AppDatabase unprovided and
# every repository constructor fails at runtime, not at build time.
./gradlew :app:hiltJavaCompileDebug --console=plain "$@"
components=app/build/generated/hilt/component_sources/debug/com/ytmusic/remote/YTMusicApplication_HiltComponents.java
[ -f "$components" ] || { echo "FAIL: Hilt generated no component" >&2; exit 1; }
grep -q 'DatabaseModule.class' "$components" || {
  echo "FAIL: SingletonC does not install DatabaseModule" >&2; exit 1; }

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.data.db.EntityMapperTest' \
  --console=plain "$@"

report=app/build/test-results/testDebugUnitTest/TEST-com.ytmusic.remote.data.db.EntityMapperTest.xml
[ -f "$report" ] || { echo "FAIL: no test report at $report" >&2; exit 1; }
tests=$(grep -o 'tests="[0-9]*"' "$report" | head -1 | grep -o '[0-9]*')
failures=$(grep -o 'failures="[0-9]*"' "$report" | head -1 | grep -o '[0-9]*')
errors=$(grep -o 'errors="[0-9]*"' "$report" | head -1 | grep -o '[0-9]*')
[ "$tests" -ge 8 ] || { echo "FAIL: only $tests mapper tests ran" >&2; exit 1; }
[ "$failures" -eq 0 ] || { echo "FAIL: $failures mapper tests failed" >&2; exit 1; }
[ "$errors" -eq 0 ] || { echo "FAIL: $errors mapper tests errored" >&2; exit 1; }

echo "PASS: Room schema has tracks/playlists/search_history; $tests mapper tests green"
