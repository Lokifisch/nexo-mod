# Website

`nexomc.dev`: a Flask app with the landing page in React (markup in `frontend/pages/nexo_client.jsx`, text dictionary EN/DE in the template). It serves the download page, `versions.json`, download redirects, a players page (counts, never names), admin pages and the [[Badge Service]] / [[Emote Service]] APIs.

- Versions are never hardcoded: `nexo_release_info()` resolves them from GitHub Releases, the same way the launcher does ([[Nexo Mod Install Policy]], [[Release Process]]).
- The mod section has a **Minecraft version menu**; each version downloads its own Tactical or Legit jar ([[Version Support]], [[Two Editions]]).
- Launcher downloads by platform: [[Release CI]].
- Deploys follow the `deploy-website` skill: back up, copy, compile check, restart, curl.
- An abuse gate protects the game APIs; do not widen it ([[Badge Service]]).
