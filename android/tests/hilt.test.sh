#!/usr/bin/env bash
# Task 2 gate: Hilt must generate a component that actually installs our modules.
# Hilt 2.61 runs its aggregating step in `hiltJavaCompileDebug`, not KSP, so the
# component sources only appear after that task. Missing @Provides or a module
# installed into the wrong component makes this compile fail.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew :app:hiltJavaCompileDebug --console=plain "$@"
src=app/build/generated/hilt/component_sources/debug/com/ytmusic/remote
[ -f "$src/Hilt_YTMusicApplication.java" ] || {
  echo "FAIL: Hilt generated no component for YTMusicApplication" >&2; exit 1; }
# SingletonC lists the modules it installs; absent ones mean @InstallIn did not
# take effect and the DI graph silently lost its providers.
for m in AppModule NetworkModule ApplicationContextModule; do
  grep -q "$m.class" "$src/YTMusicApplication_HiltComponents.java" || {
    echo "FAIL: SingletonC does not install $m" >&2; exit 1; }
done
echo "PASS: Hilt component installs AppModule + NetworkModule"
