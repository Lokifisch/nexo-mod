#!/usr/bin/env bash
# Checks the lifetime stats: number formatting against hand-worked values, and the
# store's file handling (round trip, atomic write, corrupt or partly bad files).
# NexoStatsFormat and NexoLifetimeStats import no Minecraft class, so this is plain
# javac. The store does use Gson and slf4j, which Minecraft ships; this finds copies
# in the Gradle cache (run `gradle build` once if it cannot).
#
# Run from anywhere:  Mod/tools/stats-check/run.sh
set -euo pipefail

here=$(cd -- "$(dirname -- "$0")" && pwd)
mod=$(cd -- "$here/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

jar() { find "$HOME/.gradle/caches/modules-2" -name "$1-*.jar" -not -name '*sources*' -not -name '*javadoc*' 2>/dev/null | sort -V | tail -n 1; }
gson=$(jar gson)
slf4j=$(jar slf4j-api)
[ -n "$gson" ] && [ -n "$slf4j" ] || { echo "stats-check: gson/slf4j-api not found in ~/.gradle/caches; build the mod once first" >&2; exit 2; }
cp="$gson:$slf4j"

hud="$mod/src/main/java/dev/nexoclient/nexomod/hud"
javac --release 25 -nowarn -cp "$cp" -d "$work" \
  "$hud/NexoStatsFormat.java" "$hud/NexoLifetimeStats.java" "$here/StatsCheck.java"

# slf4j without a binding prints one notice to stderr and carries on; that is expected.
java -cp "$work:$cp" dev.nexoclient.nexomod.hud.StatsCheck 2> >(grep -v '^SLF4J' >&2 || true)
