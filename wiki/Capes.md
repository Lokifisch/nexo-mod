# Capes

Custom capes (since mod 0.11.2): `capes/` with `NexoCapes`, `NexoCapeAccount`, `NexoCapeReviewScreen`, `NexoCapePhysics`, `NexoWavyCape`. Wearing a Nexo cape changes what **other Nexo Mod players** see, not the Mojang profile. Vanilla also puts the cape texture on the elytra.

- Physics: [[Wavy Cape Physics]]
- Backend, rules, review: [[Emote Service]] (capes live in the same service)
- Mod and launcher share state through [[Capes Shared State]]; the launcher side is [[Capes Screen]] and [[Cape Simulation]]
- Reviewers get a review screen; `NexoCapes.REVIEWERS` only hides the button, the server decides
- Who wears what is a public list keyed by the [[Badges]] roster hash
- Textures load lazily with a 96-texture LRU. Not built: animated capes, catalog paging
- The [[Title Screen]] figure wears your Nexo cape too
