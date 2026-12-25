# Two Editions

One source tree, two jars.

- `src/main` goes into **both** jars: that is the [[Legit Edition]].
- `src/tactical` goes into the **Tactical** jar only: [[Tactical Edition]].

Rule: anything that gives an advantage or automation vanilla withholds is Tactical-only. No code, strings or native code for it may exist in the Legit jar, because that jar is the one handed to a server admin. The two jars refuse to load together.

Each edition bundles its **own build** of the [[Rust Core]]: Legit is a plain `cargo build`, Tactical adds `--features full`. Shipping the full library in the Legit jar would put the capability on disk anyway.

Related: [[Build System]] produces both, [[Release Process]] publishes both, [[Nexo Mod Install Policy]] (launcher) picks the default edition, [[Tactical Features]] lists what is gated.
