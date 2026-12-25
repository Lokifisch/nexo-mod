# Rust Core

`rust-core/` is a JNI cdylib that backs [[Chat Tools]] (archive and filter), chunk memory ([[World Knowledge Tools]]), the [[Log Scrubber]] and similar features. Where the library is not built, those features simply do not appear.

The Java side lives in `nativecore` (and `tactical/nativecore`). The boundary is normative and written down in [[Native FFI Contract]]. Each [[Two Editions|edition]] ships its own build.

Checked by `tools/jni-symbol-check` ([[Testing Tools]]). Skipped with `-Pnexo_native_skip=true` ([[Build System]]).
