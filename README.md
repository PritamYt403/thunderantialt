# ThunderAntiAlt

**Made by PritamGaming**

Standalone Paper 26.3 plugin with SQLite-backed account records, configurable messages, account limits, admin linking, linked-main ban enforcement and automatic database backups.

## Important: offline-mode identity

Offline-mode usernames receive separate name-derived UUIDs. A standalone plugin cannot reliably prove that two different usernames belong to the same human without a trusted identity signal. Therefore this build does not auto-merge accounts using shared IP addresses: doing so can incorrectly combine players on the same Wi-Fi or carrier network. Use admin-approved linking after verifying account ownership.

## Commands

Requires `thunderantialt.admin` (default: operators).

- `/taantialt reload`
- `/taantialt list <player>`
- `/taantialt limit set <player> <amount>` — 1–100
- `/taantialt link <main-player> <alt-player>`
- `/taantialt unlink <alt-player>`

Linked accounts are checked against the main account's ban status. The default account limit is 1.

## Storage

- Database: `plugins/ThunderAntiAlt/data/accounts.db`
- Backups: `plugins/ThunderAntiAlt/backups/`
- Config: `config.yml`
- Messages: `messages.yml`

No Sonar, EssentialsX, BloodMoonPolice, VPN API or other plugin is required.

## Build

Requires Java 25 and Maven. Run `mvn clean package`; output: `target/thunderantialt.jar`. GitHub Actions builds on pushes to `main`.

Version: 1.2.0
