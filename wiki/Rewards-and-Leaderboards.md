# Rewards and Leaderboards

This page covers the referral lifecycle, standard and milestone rewards, bonus referrals, weighted raffles, and time-bounded leaderboards.

## Referral lifecycle

### 1. Claim

When a player connects through `<referrer>.<domain>` (or an admin runs `/refer admin set <player> <referrer>`):

1. XaliRefer extracts `<referrer>` and ignores reserved subdomains (`referral.reserved`, default `www`, `play`, `mc`).
2. Self-referrals (matching username or UUID) are rejected with `referral.self`.
3. XaliRefer resolves the referrer from `<prefix>player`, falling back to Paper's offline cache (`hasPlayedBefore()`). Unknown names receive `referral.unknown-referrer`.
4. Existing state is checked:
   - **Same referrer**: Ignored silently.
   - **Already completed**: Rejected with `referral.already-completed` (a player completes at most one referral).
   - **Removed by staff**: Rejected with `referral.already-referred`.
   - **Open referral for someone else**:
     - `referral.lock-in: true` (default): Rejected with `referral.locked`.
     - `referral.lock-in: false`: Switches to the new referrer and **resets referral playtime to `0`**.
5. For a new claim, `referral.window` (default `1d`) is checked against the earlier of `player.firstPlayed` and `player.first_seen`. Expired claims receive `referral.too-late` (disabled when `referral.window: 0s`).
6. `ReferralClaimEvent` fires asynchronously. If not canceled, the claim is saved to `<prefix>referral`, the player is notified, and Redis / outgoing webhooks (`referral_claimed` or `referral_switched`) fire.

### 2. Active playtime

XaliRefer subscribes to [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/)'s `PlaytimeListener`. On every flush (`counting.save-interval`, default 1 minute, and on quit), XaliRefer adds milliseconds atomically in SQL (`playtime = playtime + millis`), preventing lost updates across servers sharing a database.

- **AFK filtering**: Handled by XaliPlaytime's AFK timeout and anti-AFK-machine checks.
- **Live display**: `/refer`, `/refer list`, `/refer admin online`, menus, and PlaceholderAPI add `XaliPlaytimeApi.pendingActive(uuid)` to the saved total so progress updates smoothly between saves.
- **Removed referrals**: Soft-removed referrals earn no playtime and cannot complete until restored.

### 3. Completion

When active playtime reaches `playtime.requirement` (default `2h`), or an admin triggers `/refer admin redeem <player>` (`XaliReferApi.completeReferral` / incoming webhook `redeem`):

1. `ReferralCompleteEvent` fires asynchronously (cancellable).
2. XaliRefer executes a guarded atomic `UPDATE` (`WHERE redeemed IS NULL AND removed IS NULL ...`), ensuring the referral completes **at most once** across a network.
3. The completion timestamp (`redeemed`, UTC epoch ms) is written, caches update, and notifications are sent:
   - Referred player receives `referral.completed`.
   - Online referrer on the same server receives `referral.completed-referrer` (`announced = true`).
   - With Redis enabled, if the referrer is online on another server, that server atomically claims the announcement and notifies them immediately.
   - Offline referrers receive `referral.completed-while-away` on their next join.
4. `ReferralCompletedEvent` fires asynchronously.
5. XaliMenu's `xalirefer:completed` activator fires for online participants on that server.
6. Commands in `completion.commands` execute from console on the completing server.
7. Leaderboards refresh, Redis publishes `COMPLETED`, and outgoing webhooks emit `referral_completed`.

---

## Rewards

### Per-completion rewards

Configure `completion.commands` to reward the referrer, the referred player, or both on every completion.

**File:** `plugins/XaliRefer/config.yml`
```yaml
playtime:
  requirement: "2h" # Active playtime required before commands run

completion:
  commands:
    - "eco give {referrer} 500"                        # Currency for referrer
    - "eco give {player} 250"                          # Currency for referred player
    - "lp user {referrer} parent addtemp supporter 7d" # Temporary rank for referrer
```

| Placeholder | Value |
|---|---|
| `{player}` | Referred player's username (whitespace and control characters stripped). |
| `{player_uuid}` | Referred player's dashed UUID. |
| `{referrer}` | Referrer's username (whitespace and control characters stripped). |
| `{referrer_uuid}` | Referrer's dashed UUID. |

> [!TIP]
> With **XaliRedeem** installed, `completion.commands` can issue claimable vouchers so offline referrers receive items or currency on their next login.

### Tiered and milestone rewards

XaliRefer keeps `config.yml` focused on per-completion commands. Implement milestone bonuses (such as 3, 10, or 25 referrals) using one of these integrations:

1. **ConditionalEvents**: Listen to `net.xalitoria.refer.event.ReferralCompletedEvent` and check `getReferrerTotal()`.
2. **XaliMenu**:
   - Trigger actions with the `xalirefer:completed` activator (`role = "referrer" | "referred" | "any"`, providing `{total}`, `{player}`, `{referrer}`).
   - Gate GUI claim buttons with the `xalirefer:min_referrals` condition (`amount = 5`, `period = "all"` or any period key).
3. **Outgoing webhooks**: Consume `referral_completed` (includes updated `total`) to grant Discord roles or webstore coupons.
4. **Custom Paper plugin**: Listen to `ReferralCompletedEvent` via `net.xalitoria.refer:api` and read `event.referrerTotal`.

#### Example: Tiered referral milestones with ConditionalEvents

**File:** `plugins/ConditionalEvents/config.yml`
```yaml
Events:
  # Tier 1: 3 total referrals
  referral_milestone_3:
    type: custom
    custom_event_data:
      event: net.xalitoria.refer.event.ReferralCompletedEvent
      player_variable: getReferrerPlayer()
      variables_to_capture:
        - "%referred%;getReferredName()"
        - "%referrer%;getReferrerName()"
        - "%total%;getReferrerTotal()"
    conditions:
      - "%total% == 3"
    actions:
      default:
        - "console_command: eco give %referrer% 2500"
        - "console_command: broadcast &d%referrer% &freached &d3 referrals &fand earned $2,500!"

  # Tier 2: 10 total referrals
  referral_milestone_10:
    type: custom
    custom_event_data:
      event: net.xalitoria.refer.event.ReferralCompletedEvent
      player_variable: getReferrerPlayer()
      variables_to_capture:
        - "%referred%;getReferredName()"
        - "%referrer%;getReferrerName()"
        - "%total%;getReferrerTotal()"
    conditions:
      - "%total% == 10"
    actions:
      default:
        - "console_command: eco give %referrer% 10000"
        - "console_command: lp user %referrer% parent addtemp vip 30d"
        - "console_command: broadcast &d%referrer% &freached &d10 referrals &fand unlocked 30d VIP!"

  # Tier 3: 25 total referrals
  referral_milestone_25:
    type: custom
    custom_event_data:
      event: net.xalitoria.refer.event.ReferralCompletedEvent
      player_variable: getReferrerPlayer()
      variables_to_capture:
        - "%referred%;getReferredName()"
        - "%referrer%;getReferrerName()"
        - "%total%;getReferrerTotal()"
    conditions:
      - "%total% == 25"
    actions:
      default:
        - "console_command: eco give %referrer% 50000"
        - "console_command: broadcast &d%referrer% &freached &d25 referrals &fthanks to &d%referred%&f!"
```

See [Public API](Public-API#conditionalevents-integration) for an example that cancels claims by permission.

---

## Bonus referrals

Admins adjust a player's total without creating fake referral rows:

- `/refer admin give <player> [amount]` — adds bonus points (default `1`).
- `/refer admin take <player> [amount]` — subtracts bonus points (default `1`).
- `/refer admin setbonus <player> <amount>` — sets the bonus directly (may be `0` or negative).

Rules:
- Bonuses may be negative (e.g. `-1`). `/refer info` and `%xrefer_count_bonus%` show the signed value; the ranked total (`referrals + bonus`) is clamped to `>= 0`.
- Bonuses have no timestamp and apply **only to `all`**, never to calendar or rolling periods (`day`, `week`, `month`, `year`, `rolling_*`).
- Every change fires the cancellable `ReferralBonusChangeEvent`.

---

## Weighted raffles

Run `/refer admin raffle [period]` to draw a random winner:

- Refreshes leaderboards from the database before drawing.
- Grants **1 ticket per referral** in `period` (`all` includes bonuses; timed periods count completed referrals in that window only).
- Players with `0` referrals in that period receive `0` tickets and cannot win.
- Emits the `raffle_drawn` outgoing webhook when enabled.

---

## Time-bounded leaderboards

Period leaderboards are computed from the UTC `redeemed` timestamp in `<prefix>referral`. Counters are never reset, so changing time zones or querying any window stays consistent.

**File:** `plugins/XaliRefer/config.yml`
```yaml
leaderboard:
  refresh: "5m"                # Reload all 9 period snapshots every 5 minutes
  per-page: 10                 # Entries per page in /refer top and /refer list
  time-zone: "America/Chicago" # IANA time zone for calendar periods (blank = JVM default)
  week-starts-on: "monday"     # First day of calendar weeks (monday, sunday, etc.)
```

### Supported periods

| Period key | Window | Includes bonus? |
|---|---|---|
| `day` | Current calendar day (00:00 to next 00:00 in `leaderboard.time-zone`). | No |
| `week` | Current calendar week starting on `leaderboard.week-starts-on` (default `monday`). | No |
| `month` | Current calendar month (1st at 00:00 to 1st of next month). | No |
| `year` | Current calendar year (Jan 1 at 00:00 to Jan 1 of next year). | No |
| `rolling_day` | Last 24 hours ending now. | No |
| `rolling_week` | Last 7 days ending now. | No |
| `rolling_month` | Last 30 days ending now. | No |
| `rolling_year` | Last 365 days ending now. | No |
| `all` | All completed referrals plus admin bonuses. | **Yes** |

### Ranking, ties, and refresh timing

- **Ranking and ties**: Players with `total <= 0` are excluded. Ties share the same rank (`1, 1, 3`), ordered alphabetically by lowercase username.
- **Refresh schedule**: All 9 snapshots load in one database transaction every `leaderboard.refresh` (default `5m`), at the next midnight boundary (`nextBoundary`), and immediately after any local or Redis-replicated completion, bonus edit, removal, restore, or reset.
