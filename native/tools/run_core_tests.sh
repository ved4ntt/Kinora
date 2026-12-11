#!/usr/bin/env bash
# Compiles and runs the unit tests of the pure Kotlin core (add-on protocol, stream ranking, playback recovery, sync merge ...).
# Needs only a JDK. Downloads the Kotlin compiler once into ~/.kotlinc.   Usage: bash native/tools/run_core_tests.sh
set -euo pipefail
KOTLIN=2.2.20
HERE="$(cd "$(dirname "$0")/.." && pwd)"
if [ ! -x "$HOME/.kotlinc/kotlinc/bin/kotlinc" ]; then
  mkdir -p "$HOME/.kotlinc"
  curl -fsSL -o /tmp/kotlinc.zip "https://github.com/JetBrains/kotlin/releases/download/v$KOTLIN/kotlin-compiler-$KOTLIN.zip"
  unzip -q -o /tmp/kotlinc.zip -d "$HOME/.kotlinc"
fi
OUT="$(mktemp -d)"
"$HOME/.kotlinc/kotlinc/bin/kotlinc" -nowarn "$HERE"/shared/src/commonMain/kotlin/core/*.kt "$HERE/tools/CoreTests.kt" -include-runtime -d "$OUT/coretests.jar"
java -jar "$OUT/coretests.jar"
