# Mojang Server Id Shape

Found 2026-10-31: Mojang refuses a `serverId` that is not shaped like a real one (403 Invalid serverId). Challenges stay `nexo-(badge|emote)-<hex>`, but what goes to join/hasJoined is Minecraft's signed-hex SHA-1 of the challenge (`joinId` in `MojangIdentityProof`, `join_id` in both services). Badge registration had silently failed in every released mod because of it.

Affects [[Badges]], [[Emotes]], [[Capes]], and the services [[Badge Service]] and [[Emote Service]]. Server-side fixes are still uncommitted.
