#!/bin/sh
# Starts the dev client on the title screen, forces every mixin onto its target
# (MixinEnvironment.audit), checks the F3 coordinate replacement is installed, and quits.
# Opens a Minecraft window for ~30 s. Usage: tools/smoke/run.sh [26.3|26.4]  (default: versions/default)
# Catches what verify_mixins.py cannot: failures that only show when Mixin applies.
cd "$(dirname "$0")/../.." || exit 2
MC="${1:-$(cat versions/default)}"
LOG="$(mktemp)"
NEXOMOD_DEV_TOUR=smoke JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-27-openjdk}" \
  timeout 600 gradle runClient --no-daemon -Pnexo_native_skip=true -Pmc="$MC" >"$LOG" 2>&1
if grep -q "NEXOMOD_SMOKE OK" "$LOG"; then
  echo "smoke OK for $MC"
  grep -E "sky shader|sky pipeline|Shader.*(error|fail)|Failed to compile" "$LOG" | head -5 | sed 's/^/  note: /'
  rm -f "$LOG"
else
  echo "smoke FAILED for $MC; see $LOG" >&2
  grep -E "NEXOMOD_SMOKE|InvalidMixin|Mixin apply|Exception|Crash" "$LOG" | head -10 >&2
  exit 1
fi
