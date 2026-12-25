# Tactical Features

Only in the [[Tactical Edition]] (see [[Two Editions]]): sound radar, TNT timer, light overlay, chunk border, freecam, fullbright, ghost mode, client-side time and weather, chunk memory, state-triggered macros ([[Macros]]), bedrock hole finder, fall warning, player radar, combat log, trajectory, ore highlight, hitbox display, and the fixed-position pieces movable in the [[Layout Editor]].

Grouped notes: [[Combat Assist]], [[Aim and Stealth]], [[World Knowledge Tools]].

Details worth keeping:
- **Bedrock hole finder** flood-fills through non-bedrock inside the bedrock layers; a per-column test cannot tell a gap from ordinary dents. It scans a chunk only once its 8 neighbours arrived.
- **Hitbox display** answers the debug list's `isCurrentlyEnabled` instead of calling `setStatus`, which would save to disk.
- **Ore highlight** covers loaded chunks only; anti-xray feeds it decoys.
