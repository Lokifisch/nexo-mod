#!/usr/bin/env bash
# Checks the screenshot manager's sidecar file (config/nexomod-screenshots.json): round trip,
# normalising, search, and survival of corrupt or partly bad files. NexoScreenshotMeta imports
# no Minecraft class; it uses Gson and slf4j, found in the Gradle cache.
#
# Run from anywhere:  Mod/tools/screenshots-check/run.sh
set -euo pipefail

here=$(cd -- "$(dirname -- "$0")" && pwd)
mod=$(cd -- "$here/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

jar() { find "$HOME/.gradle/caches/modules-2" -name "$1-*.jar" -not -name '*sources*' -not -name '*javadoc*' 2>/dev/null | sort -V | tail -n 1; }
gson=$(jar gson)
slf4j=$(jar slf4j-api)
[ -n "$gson" ] && [ -n "$slf4j" ] || { echo "screenshots-check: gson/slf4j-api not found in ~/.gradle/caches; build the mod once first" >&2; exit 2; }
cp="$gson:$slf4j"

javac --release 25 -nowarn -cp "$cp" -d "$work" \
  "$mod/src/main/java/dev/nexoclient/nexomod/util/NexoScreenshotMeta.java" "$here/ScreenshotsCheck.java"
java -cp "$work:$cp" dev.nexoclient.nexomod.util.ScreenshotsCheck 2> >(grep -v '^SLF4J' >&2 || true)
