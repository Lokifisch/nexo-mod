# Emotes

`emotes/` plays animations through Player Animation Library (MIT, [[Third-party and Licences]]) in both editions. Both its Fabric and Core artifacts must be included, or it works in dev and crashes in a release jar. On 26.4+ it is not bundled; the launcher installs it ([[Nexo Mod Install Policy]], [[Build System]]).

- Shop is the wardrobe's Shop tab and is opt-in; coins are earned, never bought. Backend: [[Emote Service]].
- **Emote Sync** is on by default: it connects to the relay on any server, so other Sync users can tell you run Nexo.
- Bought emotes need a signed ticket; starters do not. `NexoEmoteAccount.TICKET_KEYS` needs the service's public key.
- Menu previews sample rotations from the file itself (`NexoEmotePreview`). The emote wheel is drag-to-arrange.
- Emotecraft is GPL and must not be copied.

Identity proof: [[Microsoft Sign-in]], [[Mojang Server Id Shape]]. Check: `emote-wire-check` ([[Testing Tools]]). Related cosmetics: [[Capes]], [[Badges]].
