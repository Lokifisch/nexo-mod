# Knockback Displacement

A QoL toggle, off by default. `KnockbackDisplacementMixin` wraps `MultiPlayerGameMode.attack`, sends a yaw+180 rotation before the attack and the real yaw after. Much weaker than first claimed: in 26.3 base knockback is aimed by position, so only the extra knockback (sprint bonus, Knockback enchant) is affected. Verified from bytecode, never on a server. Known gap: if `attack` throws between the packets, the restore is not sent.

The angle key (`NexoKnockbackAngle`, unbound) freezes the camera and turns the mouse into a pointer for four angles. Keep it off where a real anticheat runs ([[Module Profiles]]). Belongs to [[Combat Assist]].
