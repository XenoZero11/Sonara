#!/usr/bin/env bash
# Task 1 gate: the project must configure and compile.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew :app:compileDebugKotlin --console=plain "$@"
