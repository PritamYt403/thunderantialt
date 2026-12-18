# ThunderAntiAlt

**Made by PritamGaming**

Paper 26.3 plugin with SQLite-backed account records, configurable messages, account limits, admin linking, backups and VPN/proxy reputation checks.

## Important: offline-mode identity

On an offline-mode/cracked server, each username can have a different name-derived UUID. UUIDs and IP addresses alone cannot prove that two usernames belong to the same human. This build therefore does **not** automatically merge or punish players based on shared IP addresses. Separate accounts must be linked by an administrator after identity is verified through your server's trusted login process.

Without an authentication plugin or another trusted verification process, automatic alt-account detection cannot be guaranteed. Shared Wi-Fi players should not be linked just because they share an address.

## Commands

All commands require `thunderantialt.admin` (default: operators).

- `/taantialt reload` — reload config and messages.
- `/taantialt list <player>` — show main UUID, first-seen date, account limit and linked account names.
- `/taantialt limit set <player> <amount>` — set the linked account allowance (1–100).
- `/taantialt link <main-player> <alt-player>` — link a separately registered account to a verified main account.
- `/taantialt unlink <alt-player>` — detach a linked account into its own account group.

When linked accounts exceed the configured allowance, only the accounts beyond the allowance (ordered by first-seen date) are denied; the main/earliest account remains usable. A linked alt is also denied if the main account is banned.

## VPN and proxy protection\n\n- Checks incoming IPs against ProxyCheck.io during asynchronous pre-login; lookups run off the main server thread and results are cached.\n- VPN, proxy, Tor, public/web proxy and datacenter classifications are denied. Detection is reputation-based, not mathematically guaranteed; some residential VPN exits may evade detection and some legitimate networks may be misclassified.\n- The lookup provider receives the connecting IP address. Configure `vpn-protection.api-key` if you have a provider key.\n- `vpn-protection.fail-mode: DENY` blocks logins when the provider is unavailable; use `ALLOW` if uptime is more important than strict blocking.\n- Add trusted exact IPs or player UUIDs to `vpn-protection.whitelisted-ips` / `vpn-protection.whitelisted-uuids` to handle false positives. Do not whitelist broad shared networks unless you trust them.\n\n## Storage and configuration

- SQLite database: `plugins/ThunderAntiAlt/data/accounts.db`
- Backups: `plugins/ThunderAntiAlt/backups/`
- Settings: `config.yml`
- Prefix and messages: `messages.yml`
- Default account limit: 1
- Backup on startup: enabled; retention: 14

## Build

Requires Java 25 and Maven. Run `mvn clean package`. The output file is `target/thunderantialt.jar`. GitHub Actions also builds this artifact on pushes to `main`.

Author: PritamGaming  
Version: 1.1.0
