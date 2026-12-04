#!/usr/bin/env bash
# Checks the waypoint screen projection against hand-worked cases.
# NexoWaypointMath imports nothing, so no Minecraft or Gradle is needed.
# Run from anywhere:  Mod/tools/waypoint-check/run.sh
set -euo pipefail

here=$(cd -- "$(dirname -- "$0")" && pwd)
mod=$(cd -- "$here/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

javac --release 25 -nowarn -d "$work" \
  "$mod/src/main/java/dev/nexoclient/nexomod/hud/NexoWaypointMath.java" \
  "$here/WaypointCheck.java"

java -cp "$work" dev.nexoclient.nexomod.hud.WaypointCheck
