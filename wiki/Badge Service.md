# Badge Service

A Flask blueprint (`BadgeService/`, local git, deliberately no remote) mounted at `/nexo/api/v1`. Owns the roster used by [[Badges]].

- Stores only `sha256(uuid)[:8]`, unsalted on purpose, so a database copy cannot enumerate members.
- Identity via Mojang join/hasJoined ([[Mojang Server Id Shape]]); challenges are single use.
- Registration is renewed daily and members unseen for 60 days are pruned.
- Live player count (`/presence`) uses 16 random bytes per launch, never tied to the roster ([[Privacy Principles]]); shown on the [[Title Screen]].
- `/stats` is aggregate only.
- The Mod ships the default base URL on the old site host, so that host stays exempt from the Nexo-host gate ([[Website]]).

Wire format check: `badge-format-check` ([[Testing Tools]]). Sibling: [[Emote Service]].
