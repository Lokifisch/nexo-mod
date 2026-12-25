# Account Store

Accounts are saved AES-256-GCM encrypted with a key derived from machine hardware (`docs/SHARED-ACCOUNT-STORE.md`). A second copy, `accounts.kc.dat`, is encrypted under a random key kept in the OS keyring and is only read when the hardware key stops working ([[Keyring Copy]]).

Shared with the launcher: [[Shared Account Store]]. Feeds [[Microsoft Sign-in]]. Weakness: the hardware inputs are not secret, so it stops a copied file, not a process running as the user.
