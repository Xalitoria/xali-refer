# Network and Domains

XaliRefer tracks referrals automatically using the hostname a player types when connecting to your server. This page explains DNS setup, exact subdomain parsing rules, the signed Velocity relay protocol, multi-server database & Redis synchronization, and IP-based alt review.

## Custom referral domain tracking

Every player automatically owns a personal referral address in the form `<player>.<domain>` (for example, `audizian.xalitoria.com` when `domain: xalitoria.com`). Players can copy their clickable address with `/refer ip` or through the shipped XaliMenu `xalirefer:share` button.

### DNS setup

For any `<player>.<domain>` hostname to resolve to your server or proxy, add a **wildcard DNS record** at your DNS provider:

| Record type | Host / Name | Value / Target | Purpose |
|---|---|---|---|
| `A` *(or `CNAME`)* | `*` | `<proxy-or-server-IP>` | Routes every `<player>.<domain>` to your Minecraft endpoint. |
| `A` *(optional)* | `@` / `play` | `<proxy-or-server-IP>` | Keeps your normal server address working. |

> [!NOTE]
> Minecraft clients send the hostname they connected to inside the handshake packet. If you use an **SRV** record on a non-standard port, note that wildcard SRV records (`_minecraft._tcp.*`) are not supported by all DNS providers—using the default port `25565` with a wildcard `A` record is the most reliable setup.

> [!WARNING]
> If you sit behind a DDoS mitigation proxy (such as **TCPShield** or **Cloudflare Spectrum**), make sure it preserves the original client handshake hostname (virtual host) and forwards the player's real IP address. Rewriting the handshake host to a fixed backend domain prevents XaliRefer from seeing `<player>.<domain>`.

### Exact hostname parsing rules

When a player connects, `ReferralService.referrerName(host, domain)` parses the hostname as follows:

1. Trims whitespace and converts the hostname to lowercase.
2. Strips a trailing `:port` (if present) and any trailing DNS root dot (`.`).
3. Verifies the hostname ends with `.<domain>` (case-insensitive; any leading/trailing dots in `config.yml`'s `domain` are normalized).
4. Extracts the prefix before `.<domain>` and validates it against `^[a-z0-9_]{1,24}$`:
   - `Audizian.Xalitoria.COM` → `audizian`
   - `audizian.xalitoria.com:25565` → `audizian`
   - `audizian.xalitoria.com.` → `audizian`
   - `xalitoria.com` (bare domain) → ignored
   - `a.b.xalitoria.com` (nested subdomain with a dot) → ignored
   - `audizian.otherdomain.com` → ignored
5. Compares the extracted label against `referral.reserved` (default: `www`, `play`, `mc`). Reserved labels are silently ignored with no chat message.

> [!TIP]
> Add every non-player subdomain your network uses (such as `lobby`, `eu`, `na`, `store`, `beta`) to `referral.reserved` so players joining through those addresses never receive an "unknown referrer" warning.

---

## Standalone vs. Velocity architecture

### Standalone server (`proxy.enabled: false`)

When running a single Paper/Folia server without Velocity:
1. `PlayerListener` captures `AsyncPlayerPreLoginEvent.hostname` for allowed logins into a bounded in-memory map (`MAX_PENDING = 256`).
2. In `PlayerJoinEvent`, XaliRefer loads the player's arrival data (`arrive`), logs their IP if `log.enabled: true`, and passes the captured hostname to `ReferralService.refer(...)`.

### Velocity network (`proxy.enabled: true`)

Behind Velocity, backend servers only see Velocity's connection, not the hostname the client typed. XaliRefer solves this with its companion Velocity plugin (`xali-refer-<version>-velocity.jar`):

```
Client connects to "audizian.example.com"
        │
        ▼
┌───────────────────────────────────────────┐
│ Velocity Proxy (xali-refer-velocity.jar)  │
│  • Reads player.virtualHost on initial    │
│    ServerPostConnectEvent (prev == null)  │
│  • Seals Joined(uuid, host) with          │
│    HMAC-SHA256 + timestamp (SignedFrames) │
│  • Blocks client-originated frames on     │
│    channel "xalirefer:main"               │
└─────────────────────┬─────────────────────┘
                      │ Plugin message: xalirefer:main
                      ▼
┌───────────────────────────────────────────┐
│ Paper / Folia (xali-refer-paper.jar)      │
│  • Reads Velocity secret from             │
│    config/paper-global.yml                │
│  • Verifies HMAC-SHA256, version (1),     │
│    ±60s clock skew, and player UUID match │
│  • Runs ReferralService.refer(player,host)│
└───────────────────────────────────────────┘
```

Key security and behavior guarantees:
- **Initial connect only**: Velocity relays the virtual host only when `event.previousServer == null` (first backend server of a network session), not when switching between Lobby, Survival, and Skyblock.
- **Anti-spoofing (`SignedFrames`)**: Every frame on `xalirefer:main` carries a 32-byte HMAC-SHA256 signature, 1-byte protocol version (`1`), and 8-byte UTC epoch-ms timestamp signed with Velocity's modern forwarding secret.
  - Frames with a missing, invalid, or wrong-secret signature are silently discarded.
  - Frames older or newer than **60 seconds** (clock skew) are rejected to prevent replay attacks.
  - Paper verifies `joined.player == player.uniqueId` so a frame cannot target another player.
  - Velocity intercepts `PluginMessageEvent` on `xalirefer:main` and marks it handled so clients cannot inject raw frames toward backend servers.
  - Hostnames longer than `255` characters (`Protocol.MAX_HOST`) are dropped.

---

## Multi-server database sharing

When all backend Paper/Folia servers share one **MariaDB** or **MySQL** database (`database.type: mariadb` or `mysql`):

- A player can join Lobby through `alice.example.com` (claiming the referral), switch to Survival to earn active playtime, and finish on Skyblock.
- Playtime increments are applied atomically in SQL (`playtime = playtime + millis`), preventing lost updates across servers.
- Referral completion uses a guarded `UPDATE ... WHERE redeemed IS NULL AND removed IS NULL` (also checking `expectedReferrer` and `minPlaytimeMillis`), so a referral completes **exactly once** network-wide even under concurrent saves.
- Console reward commands (`completion.commands`) run on whichever server completes the referral.

---

## Cross-server sync with Redis

Enabling `redis.enable: true` (pointing all backend servers at the same Redis host and `redis.prefix`, default `xalirefer`) adds real-time network coordination:

| Feature | Redis channel / key | Behavior |
|---|---|---|
| **Event & cache invalidation** | `<prefix>:events` | Broadcasts `CLAIMED`, `SWITCHED`, `COMPLETED`, `REMOVED`, `RESTORED`, `RESET`, and `BONUS_CHANGED` so every server immediately invalidates stale caches and refreshes leaderboards. |
| **Instant completion alerts** | `<prefix>:events` (`COMPLETED`) | If a player completes Alice's referral on Survival while Alice is online on Lobby, Lobby atomically claims the announcement (`ReferralRepository.claimAnnouncement`) and notifies Alice immediately instead of waiting for her next login. |
| **Shared locale sync** | `<prefix>:messages` (`VersionedHash`) | Uses Redis's server clock for newest-save-wins synchronization of `language/<language>.yml` in memory across servers without overwriting local files on disk. |

If Redis goes offline, XaliRefer logs a single warning and continues running normally against the shared database and local caches, automatically reconnecting with exponential backoff (1s up to 30s).

---

## Alt policy and IP logging

XaliRefer **does not hard-block** referrals from shared IP addresses. Families, roommates, and school/dorm networks legitimately share an IP, and hard IP bans cause frustrating false positives.

Instead, when `log.enabled: true` (the default):
- Every join records `(player_uuid, normalized_ip, last_name, first_seen, last_seen)` in `<prefix>ip` (IPv6 addresses are normalized to canonical full lowercase form with zone IDs stripped, so `::1` matches `0:0:0:0:0:0:0:1`).
- Staff with `xalirefer.log` can audit players with `/refer admin log player <player>`, `/refer admin log alts <player>`, and `/refer admin log ip <address>`.
- Staff with `xalirefer.review` can remove unfair referrals with `/refer admin log remove <player>` (or restore them with `/refer admin log restore <player>`).

> [!NOTE]
> `/refer admin log alts` reads at most `1,000` sighting rows (`IpRepository.ALT_ROWS`) to protect database performance if many players share a single proxy or CGNAT address.
