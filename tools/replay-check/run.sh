#!/usr/bin/env bash
# Runs the replay encode command against a real ffmpeg (must be on the PATH).
# NexoReplayCommand imports nothing from Minecraft, so no Gradle is needed.
# Run from anywhere:  Mod/tools/replay-check/run.sh
set -euo pipefail

command -v ffmpeg >/dev/null || { echo "ffmpeg is not on the PATH"; exit 2; }
here=$(cd -- "$(dirname -- "$0")" && pwd)
mod=$(cd -- "$here/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

javac --release 25 -nowarn -d "$work" \
  "$mod/src/main/java/dev/nexoclient/nexomod/replay/NexoReplayCommand.java" \
  "$here/ReplayCheck.java"

java -Djava.awt.headless=true -cp "$work" dev.nexoclient.nexomod.replay.ReplayCheck
