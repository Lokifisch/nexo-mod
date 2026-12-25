# Wavy Cape Physics

Written from scratch (the original Wavy Capes licence forbids copying, see [[Third-party and Licences]]). The cape is 17 horizontal lines with Verlet momentum, gravity and drag in world space, pushed out of a head box. Strength: Off, Calm (default) or Lively, set in [[Quick Settings]] and in the [[Capes]] tab.

Two guards stay: `MAX_RELATIVE` limits each line's speed relative to the shoulders, and head collision is skipped at or below shoulder height. Swimming, sleeping and riptide use vanilla's cape; players past 32 blocks get the stiff one.

Checked by `cape-physics-check` ([[Testing Tools]]). The launcher has its own 2D port: [[Cape Simulation]].
