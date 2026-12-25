# Emote Service

Flask blueprint plus relay for [[Emotes]], the coin wallet and [[Capes]] (API at `/nexo/emotes/api/v1`). Two deliberately separate processes: the API knows the account (keyed `HMAC(secret, uuid)`) and never the Minecraft server; the relay knows hashed rooms and encrypted bytes in memory only, never the account.

- Coins are earned only; no real money.
- Capes: uploads are re-encoded, named by SHA-256, five non-rejected per account, reviewed before they show; reviewers are a fixed admin list. Review lives on the [[Website]], in the launcher ([[Capes Screen]]) and in the mod ([[Capes]]). A public worn list is keyed by the [[Badge Service]] roster hash and never stores the account key.
- Website admin panel has an Emotes tab with a players view.
- Still uncommitted, so the deployed copy is the only full one besides local disk.

Identity: [[Mojang Server Id Shape]]. Privacy trade-off: [[Privacy Principles]]. Test: `emote-wire-check` ([[Testing Tools]]).
