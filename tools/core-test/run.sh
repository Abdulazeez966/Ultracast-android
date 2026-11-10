#!/bin/sh
# Compiles the app's pure-Kotlin core and runs its tests on this computer (no Android needed).
# Needs the Kotlin compiler: kotlinc on your PATH, or set KOTLINC=/path/to/kotlinc
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$HERE/../.."
OUT="${TMPDIR:-/tmp}/uc-core-test"
rm -rf "$OUT"; mkdir -p "$OUT"
"${KOTLINC:-kotlinc}" -nowarn "$ROOT"/app/src/main/java/com/rheo/ultracast/core/*.kt "$HERE/CoreTest.kt" -include-runtime -d "$OUT/t.jar"
java -cp "$OUT/t.jar" CoreTestKt "$HERE/fixtures.json"

# Optional: also talk to the real laptop code (needs node and the laptop project folder next to this one)
LAPTOP="${LAPTOP_DIR:-$ROOT/../ultracast-windows}"
if command -v node >/dev/null 2>&1 && [ -f "$LAPTOP/renderer/transfer.js" ]; then
  "${KOTLINC:-kotlinc}" -nowarn "$ROOT"/app/src/main/java/com/rheo/ultracast/core/*.kt "$HERE/InteropTest.kt" -include-runtime -d "$OUT/i.jar"
  java -cp "$OUT/i.jar" InteropTestKt "$LAPTOP" "$HERE/interop-peer.js"
  "${KOTLINC:-kotlinc}" -nowarn "$ROOT"/app/src/main/java/com/rheo/ultracast/core/*.kt "$HERE/HandshakeLive.kt" -include-runtime -d "$OUT/h.jar"
  java -cp "$OUT/h.jar" HandshakeLiveKt "$LAPTOP" "$HERE/server-peer.js"
fi
