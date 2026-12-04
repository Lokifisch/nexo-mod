#!/usr/bin/env bash
# Checks the module preset tables and the first-run wizard's "already done?" rule.
# NexoPresets and NexoSetupLogic import no Minecraft class, so this is plain javac.
#
# Run from anywhere:  Mod/tools/preset-check/run.sh
set -euo pipefail

here=$(cd -- "$(dirname -- "$0")" && pwd)
mod=$(cd -- "$here/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

screen="$mod/src/main/java/dev/nexoclient/nexomod/screen"
javac --release 25 -nowarn -d "$work" "$screen/NexoPresets.java" "$screen/NexoSetupLogic.java" "$here/PresetCheck.java"
java -cp "$work" dev.nexoclient.nexomod.screen.PresetCheck
