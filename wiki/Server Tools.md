# Server Tools

- **Quick servers** and Quick Join on the [[Title Screen]]
- **Switch Server** button on the pause screen ([[Menu Skin and Themes]])
- Window title `Nexo Client <version> <server>`; a server without its own name is left out so an address cannot reach the title (`WindowTitleMixin`)
- **Server resource packs** (`NexoServerPacks`): remembers each server's pack and copies it into `resourcepacks/` on request
- **NexoSMP** (`smp.nexomc.dev`) is added to `servers.dat` once; it refuses a file that does not read cleanly. The title card skips it on purpose so the owner's server logs no launches ([[Privacy Principles]])
- Auto-reconnect on the disconnect screen only (3 tries, Esc cancels)

Checks: `windowtitle-check`, `defaultserver-check` ([[Testing Tools]]). Related hosting: [[Paper Server Hosting]], [[LAN Tunnel]].
