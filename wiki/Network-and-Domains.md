# Network and Domains

XaliRefer identifies referrals from the hostname a player connects with. This page covers DNS setup, hostname parsing, creator join domains, standalone vs. Velocity routing, database and Redis sync, and IP-based alt review.

## Referral domain tracking

Each player's referral address is `<player>.<domain>` (for example, `audizian.xalitoria.com` when `domain: xalitoria.com`). Players copy their address with `/refer ip` or the shipped XaliMenu `xalirefer:share` button.

### DNS setup

Add a **wildcard DNS record** at your DNS provider so every `<player>.<domain>` resolves to your proxy or server:

| Type | Host / Name | Target | Purpose |
|---|---|---|---|
| `A` *(or `CNAME`)* | `*` | `<proxy-or-server-IP>` | Routes every `<player>.<domain>` to your Minecraft endpoint. |
| `A` *(optional)* | `@` / `play` | `<proxy-or-server-IP>` | Keeps the normal server address working. |

> [!NOTE]
> Minecraft sends the typed hostname in the handshake packet. Wildcard SRV records (`_minecraft._tcp.*`) are not supported by many DNS providers; using port `25565` with a wildcard `A` record is the most reliable setup.

> [!WARNING]
> Behind DDoS proxies (**TCPShield**, **Cloudflare Spectrum**, etc.), pass through the original client virtual host and real IP address. Rewriting the handshake hostname to a fixed backend domain hides `<player>.<domain>` from XaliRefer.

### Hostname parsing rules

`ReferralService.referrerName(host, domain)` parses incoming hostnames in five steps:

1. Trims whitespace and converts to lowercase.
2. Strips trailing `:port` and trailing DNS dot (`.`).
3. Verifies the hostname ends with `.<domain>` (case-insensitive; leading/trailing dots in `config.yml`'s `domain` are normalized).
4. Extracts the single label immediately before `.<domain>` and matches it against `^[a-z0-9_]{1,24}$`:
   - `Audizian.Xalitoria.COM` → `audizian`
   - `audizian.xalitoria.com:25565` → `audizian`
   - `audizian.xalitoria.com.` → `audizian`
   - `xalitoria.com` (bare domain) → ignored
   - `a.b.xalitoria.com` (nested subdomain containing a dot) → ignored
   - `audizian.otherdomain.com` → ignored
5. Ignores labels listed in `referral.reserved` (default: `www`, `play`, `mc`) silently with no chat message.

### Domain configuration examples

#### Standard root domain (`<player>.example.com`)

Players and creators share `<username>.example.com` (for example, `alexplays.example.com`):

**File:** `plugins/XaliRefer/config.yml`
```yaml
domain: "example.com" # Matches <username>.example.com

referral:
  window: "1d"
  lock-in: true
  # Non-player subdomains to ignore so joins never warn "unknown referrer"
  reserved:
    - "www"
    - "play"
    - "mc"
    - "lobby"
    - "eu"
    - "na"
    - "store"
    - "beta"
```

#### Dedicated referral or creator subdomain (`<creator>.play.example.com`)

To keep the root domain (`example.com`) separate and host referral/creator links under a subdomain, add a wildcard DNS record for `*.play` pointing to your proxy or server and set `domain` to `play.example.com`:

**File:** `plugins/XaliRefer/config.yml`
```yaml
domain: "play.example.com" # Matches <creator>.play.example.com (e.g. alexplays.play.example.com)

referral:
  window: "2d"             # 48-hour claim window for incoming viewers
  lock-in: true
  reserved:
    - "www"
    - "mc"
    - "eu"
    - "na"
```

> [!TIP]
> Put the player's or creator's Minecraft username **first** (`<creator>.<domain>`). Because XaliRefer parses only the single label before `.<domain>`, nested hostnames such as `play.creator.example.com` are ignored when `domain` is `example.com` (and if `domain` were `creator.example.com`, `play.creator.example.com` would look up username `play`, which is reserved by default). Add all non-player subdomains (`lobby`, `eu`, `na`, `store`, `beta`) to `referral.reserved`.

---

## Standalone vs. Velocity architecture

### Standalone (`proxy.enabled: false`)

1. `PlayerListener` stores `AsyncPlayerPreLoginEvent.hostname` for allowed logins in a bounded in-memory map (`MAX_PENDING = 256`).
2. On `PlayerJoinEvent`, XaliRefer loads arrival state, logs the IP if `log.enabled: true`, and passes the hostname to `ReferralService.refer(...)`.

### Velocity (`proxy.enabled: true`)

Backend servers behind Velocity only see the proxy connection. `xali-refer-<version>-velocity.jar` relays the client's virtual host over a signed channel:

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

Security and routing rules:
- **Initial connect only**: Velocity relays the virtual host only when `event.previousServer == null`, not on backend server switches.
- **Anti-spoofing (`SignedFrames`)**: Every frame on `xalirefer:main` carries a 32-byte HMAC-SHA256 signature, 1-byte protocol version (`1`), and 8-byte UTC epoch-ms timestamp signed with Velocity's modern forwarding secret.
  - Missing, invalid, or wrong-secret signatures are discarded silently.
  - Timestamps skewed by more than **60 seconds** are rejected to prevent replay attacks.
  - Paper verifies `joined.player == player.uniqueId`.
  - Velocity intercepts `PluginMessageEvent` on `xalirefer:main` so clients cannot inject frames.
  - Hostnames longer than `255` characters (`Protocol.MAX_HOST`) are dropped.

---

## Multi-server database sharing

When all backend servers share one MariaDB or MySQL database (`database.type: mariadb` or `mysql`):

- A player can claim a referral on Lobby, earn active playtime on Survival, and complete on Skyblock.
- Playtime increments run atomically in SQL (`playtime = playtime + millis`).
- Completion uses a guarded `UPDATE ... WHERE redeemed IS NULL AND removed IS NULL` (checking `expectedReferrer` and `minPlaytimeMillis`), ensuring single completion across the network.
- `completion.commands` execute on whichever server completes the referral.

---

## Cross-server sync with Redis

Point all backend servers at the same Redis instance and `redis.prefix` (default `xalirefer`) to synchronize state in real time.

**File:** `plugins/XaliRefer/config.yml`
```yaml
redis:
  enable: true
  host: "127.0.0.1"
  port: 6379
  username: ""
  password: "redis-password"
  ssl: false
  prefix: "xalirefer" # Change if separate networks share one Redis server
```

| Feature | Channel / key | Behavior |
|---|---|---|
| Cache and leaderboard sync | `<prefix>:events` | Broadcasts `CLAIMED`, `SWITCHED`, `COMPLETED`, `REMOVED`, `RESTORED`, `RESET`, and `BONUS_CHANGED` so every server invalidates caches and refreshes leaderboards. |
| Cross-server completion alerts | `<prefix>:events` (`COMPLETED`) | When a referral finishes on Survival while the referrer is on Lobby, Lobby atomically claims the announcement (`ReferralRepository.claimAnnouncement`) and notifies them immediately. |
| Shared language sync | `<prefix>:messages` (`VersionedHash`) | Syncs `language/<language>.yml` changes in memory across servers using Redis's server clock (newest save wins) without overwriting local files on disk. |

If Redis disconnects, XaliRefer logs one warning, continues running against the database and local caches, and reconnects with exponential backoff (1s up to 30s).

---

## Alt policy and IP logging

XaliRefer **does not hard-block** referrals from shared IP addresses, avoiding false positives for households, roommates, and dorm networks.

When `log.enabled: true` (default):
- Every join records `(player_uuid, normalized_ip, last_name, first_seen, last_seen)` in `<prefix>ip` (IPv6 addresses normalize to full lowercase form without zone IDs, so `::1` matches `0:0:0:0:0:0:0:1`).
- Staff with `xalirefer.admin` and `xalirefer.log` inspect accounts via `/refer admin log player`, `/refer admin log alts`, and `/refer admin log ip`.
- Staff with `xalirefer.review` remove or restore unfair referrals via `/refer admin log remove` and `/refer admin log restore`.

> [!NOTE]
> `/refer admin log alts` reads at most `1,000` sighting rows (`IpRepository.ALT_ROWS`) to limit database load on shared proxy or CGNAT addresses.
