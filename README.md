# ThunderAntiAlt

**Made by PritamGaming**

Paper plugin for strict main-account registration and configurable account limits on offline-mode servers.

## Offline-mode identity warning

Offline-mode UUIDs are derived from player names and are not proof of identity. A plugin cannot reliably determine that two different names belong to the same human using UUIDs or IP addresses alone. IP matches are only risk signals; they must not automatically merge or ban players. For reliable identity, pair this plugin with a trusted authentication plugin and require a verified main-account claim.

## Design goals

- First verified account becomes the main account.
- Default account limit: 1.
- Admin-controlled account limits and account listing.
- Additional accounts require explicit admin approval/linking; a higher numeric limit alone does not identify the person.
- Persistent SQLite storage, backups, configurable messages and prefix.
- Optional privacy-conscious IP-hash risk signals, never identity proof.

Author: PritamGaming  
Version: 1.0.0
