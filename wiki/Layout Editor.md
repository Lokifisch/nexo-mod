# Layout Editor

"Edit HUD layout" in [[Quick Settings]]. Almost everything on screen is draggable and resizable: Nexo elements, the vanilla hotbar, health, hunger, air, armour, XP, held-item name, titles, tab list, stack count, and in Tactical the crit marks, range marks, fall warning, radars and server view ([[Tactical Features]]).

Not movable on purpose: the crosshair, vanilla chat, hit flash and spectator menu.

Mechanism: `NexoHudSlots` wraps each piece in a pose translation from its **anchor** to the saved position, so the anchor must match where the piece really draws. `NexoHudLayout` stores positions by string key, so the other edition's keys survive. Pieces: [[HUD]]. Waypoint markers: [[Waypoints]].
