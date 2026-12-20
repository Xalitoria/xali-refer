# XaliRefer

**XaliRefer** is a Folia-safe player referral plugin for Paper, Folia, and Velocity networks. Reward players when invited friends reach an active playtime goal (tracked by XaliPlaytime), with milestone rewards, personal join addresses (like `player.example.com`), leaderboards, and a Java API.

**AI assistance:** We use AI to help write code, tests, and docs. A human carefully reviews and tests everything before release.

> [!WARNING]
> **0.x.x — Early Development:** XaliRefer is on `0.7.4` and in active development. Configs, commands, APIs, and saved data can change between minor updates. Back up your server and check the release notes or commit log before updating.

## Documentation

Read the full guides on the **[Xalitoria Wiki](https://wiki.xalitoria.com/xali-refer/)**, or browse the Markdown sources in [`wiki/`](wiki/):

- [Home](wiki/Home.md) — overview and quick start
- [Installation](wiki/Installation.md) — Paper, Folia, and Velocity setup
- [Configuration](wiki/Configuration.md) — `config.yml`, cooldowns, anti-abuse, and webhooks
- [Rewards and Leaderboards](wiki/Rewards-and-Leaderboards.md) — playtime goals, milestones, and rolling leaderboards
- [Network and Domains](wiki/Network-and-Domains.md) — personal join subdomains, Velocity relay, and Redis sync
- [Commands and Permissions](wiki/Commands-and-Permissions.md) — commands, aliases, and permission nodes
- [Placeholders](wiki/Placeholders.md) — PlaceholderAPI (`%xrefer_...%`) and language placeholders
- [Public API](wiki/Public-API.md) — `net.xalitoria.refer:api` (`0.7.4`, `MPL-2.0`)
- [Troubleshooting](wiki/Troubleshooting.md) — common fixes and diagnostics

## Features

- **Playtime-verified referrals:** confirms invited players are genuinely active through [XaliPlaytime](../playtime/README.md) before paying rewards.
- **Personal join domains:** track referrals automatically when friends connect through a player's subdomain on Velocity.
- **Milestones and leaderboards:** reward repeat referrers and rank top inviters across daily, weekly, monthly, and all-time windows.
- **GUIs and webhooks:** ships XaliMenu screens and signed HTTP webhooks for web dashboards or Discord bots.

## Requirements

- **Server:** Paper or Folia `26.2+` on **Java 25** (Velocity `4.x` optional for subdomains and network sync).
- **Required plugin:** [XaliPlaytime](../playtime/README.md).
- **Optional integrations:** PlaceholderAPI, XaliMenu, PremiumVanish, SuperVanish, ConditionalEvents.

## Public API

Add `net.xalitoria.refer:api:0.7.4` as `compileOnly` (never shade it). See [Public API](wiki/Public-API.md).

## Building

From the workspace root (see [`../README.md`](../README.md)):

```console
user $ scripts/xali build refer --jar
```

Paper and Velocity jars are written to `build/libs/refer/`.

## License

Copyright (C) 2026 Xalitoria. Licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`), see [`LICENSE`](LICENSE). The `api` module is licensed under the **Mozilla Public License Version 2.0** (`MPL-2.0`), see [`api/LICENSE`](api/LICENSE).
