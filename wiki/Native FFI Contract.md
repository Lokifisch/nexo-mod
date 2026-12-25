# Native FFI Contract

`rust-core/FFI_CONTRACT.md` defines how Java and Rust talk. Neither compiler checks the other side, so the contract is the safety net. `ABI_VERSION` is 2; Java refuses to load the library on a mismatch.

Part of [[Rust Core]]. Verified with the JNI symbol check in [[Testing Tools]].
