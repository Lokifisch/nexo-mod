# Title Screen

A custom title screen: account chip ([[Microsoft Sign-in]]), player count ([[Badge Service]] presence), What's new, Quick Join ([[Server Tools]]), and a 3D player figure that moves like the launcher's Home figure ([[Home Screen]]).

With a cape the figure is drawn as three separate queued models (body, cape, head) sorted farthest first, because separate draws share no depth buffer. It wears the player's Nexo cape, read from [[Capes Shared State]].

Never builds an `ItemStack` on anything reachable from a fresh title screen: item components are unbound until a world loads (dev tour `cold` tests this).

Styled by [[Menu Skin and Themes]]. Adds the NexoSMP default server once ([[Server Tools]]).
