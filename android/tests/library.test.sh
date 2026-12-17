#!/usr/bin/env bash
# Task 12 gate: library logic (liked songs, playlists, playlist detail, offline).
#
# What it proves:
#  1. `:app:compileDebugKotlin` -- LibraryScreen, LikedSongsScreen,
#     PlaylistsScreen, PlaylistDetailScreen and PlaylistEditorDialog compile
#     into the app.
#  2. `:app:testDebugUnitTest --tests ...` runs the real tests:
#       - LibraryViewModelTest: library loads liked songs + playlists, failed
#         load errors, play-all/shuffle/tap send PlayPlaylist/PlayTrack + start
#         the service, swipe-remove sends Dislike and clears the cached like,
#         offline swipe keeps the row, create playlist trims + validates +
#         exposes the id once, offline play errors without starting service,
#         tab selection, offline banner tracks socket state, dismissals.
#       - PlaylistDetailViewModelTest: load title/tracks, failed load, moving
#         rows sends every row's new index, no-op/out-of-range moves ignored,
#         failed reorder rolls back, missing setVideoId blocks edits, remove
#         sends setVideoId, failed remove keeps row, tap/play-all/shuffle send
#         commands, offline play errors, offline banner, error dismissal.
#       - LibraryRepositoryTest: cached-like clearing for swipe-to-remove.
#
# What it does NOT prove: Compose rendering / swipe / drag gestures (device
# needed); Hilt graph checked separately with `:app:hiltJavaCompileDebug`.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :app:compileDebugKotlin --console=plain "$@"

./gradlew :app:testDebugUnitTest \
  --tests 'com.ytmusic.remote.presentation.library.*' \
  --tests 'com.ytmusic.remote.data.repository.LibraryRepositoryTest' \
  --tests 'com.ytmusic.remote.data.repository.PlaylistRepositoryTest' \
  --tests 'com.ytmusic.remote.domain.usecase.LibraryUseCasesTest' \
  --tests 'com.ytmusic.remote.domain.usecase.PlaylistUseCasesTest' \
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

check com.ytmusic.remote.presentation.library.LibraryViewModelTest 15
check com.ytmusic.remote.presentation.library.PlaylistDetailViewModelTest 16

echo "PASS: library green -- liked songs, playlists, playlist detail reorder/remove and offline handling"
