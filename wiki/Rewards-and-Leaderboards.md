# Rewards and Leaderboards

When a new friend joins with a player's link and plays actively long enough, both players can earn rewards. This guide covers every step of a referral, milestone rewards, bonuses, raffles, and timed leaderboards.

## Referral Lifecycle

### 1. Claim

When a player joins through `<referrer>.<domain>` (or an admin runs `/refer admin set <player> <referrer>`):

1. XaliRefer reads `<referrer>` from the join address and skips reserved names (`referral.reserved`, default `www`, `play`, `mc`).
2. Self-referrals are blocked right away. Mutual (`A ↔ B`) and circular loops (`A → B → C → A`, up to 64 hops) are blocked too.
3. XaliRefer checks that the referrer has joined the server before. Unknown names see the "unknown referrer" message.
4. Existing referral status is checked:
   - **Same referrer:** Ignored quietly.
   - **Already completed:** Blocked with the "already completed" message (each player can finish at most one referral).
   - **Removed by staff:** Blocked with the "already referred" message.
   - **Open referral for someone else:**
     - `referral.lock-in: true` (default): Blocked with the "locked" message.
     - `referral.lock-in: false`: Switches to the new referrer and **resets referral playtime to `0`**.
5. For a brand-new claim, XaliRefer checks `referral.window` (default `1d`) against when the player first joined. Late joins get the "too late" message (set `referral.window: "0s"` to disable this limit).
6. Other plugins can allow or cancel the claim. If allowed, the claim saves, the player gets notified, Redis clears caches on other servers, and outgoing webhooks fire.

### 2. Active Playtime

XaliRefer listens to [XaliPlaytime](https://wiki.xalitoria.com/xali-playtime/) for active playtime. Every time XaliPlaytime saves (every 1 minute by default and on quit), XaliRefer adds the new active time safely so multiple servers never overwrite each other.

- **AFK filtering:** Handled automatically by XaliPlaytime's AFK timeout and anti-AFK-machine rules.
- **Live progress:** `/refer`, `/refer list`, `/refer admin online`, menus, and PlaceholderAPI add live unsaved playtime so progress updates smoothly between saves.
- **Removed referrals:** Referrals removed by staff stop earning playtime and cannot finish unless restored.

### 3. Completion

Once active playtime hits `playtime.requirement` (default `2h`), or an admin runs `/refer admin redeem <player>`:

1. Other plugins get a chance to cancel the completion.
2. XaliRefer marks the referral complete safely in the database so it finishes **only once**, even across a multi-server network.
3. Messages go out:
   - The referred player gets the completion message.
   - If the referrer is online on the same server, they get the referrer completion message right away.
   - With Redis on, if the referrer is online on another server, that server notifies them right away.
   - If the referrer is offline, they see a "completed while away" summary the next time they join.
4. Completion hooks run (for other plugins and XaliMenu's `xalirefer:completed` event trigger), and `completion.commands` run in the console on the completing server.
5. Leaderboards rebuild, Redis clears caches and rebuilds leaderboards on other servers, and outgoing webhooks send `referral_completed`.

> [!NOTE]
> You can edit every chat message under `referral:` in `plugins/XaliRefer/language/en-us.yml`. Developers hooking into claim or completion events can find the Java event names on [Public API](Public-API).

## Rewards

### Per-Completion Rewards

Use `completion.commands` to reward the referrer, the new player, or both whenever a referral finishes:

**File:** `plugins/XaliRefer/config.yml`
```yaml
playtime:
  requirement: "2h"              # Active playtime required before commands run

completion:
  commands:
    - "eco give {referrer} 500"                        # Money for the referrer
    - "eco give {player} 250"                          # Welcome bonus for the new player
    - "lp user {referrer} parent addtemp supporter 7d" # 7-day rank for the referrer
```

| Placeholder | Value |
|---|---|
| `{player}` | Referred player's username. |
| `{player_uuid}` | Referred player's UUID. |
| `{referrer}` | Referrer's username. |
| `{referrer_uuid}` | Referrer's UUID. |

> [!TIP]
> With [XaliRedeem](https://wiki.xalitoria.com/xali-redeem/) installed, `completion.commands` can give claimable vouchers. That way offline referrers can safely claim items or prizes the next time they log in.

### Tiered and Milestone Rewards

`config.yml` runs rewards for every single referral. For milestone tiers (like 3, 10, or 25 referrals), pick any of these options:

1. **ConditionalEvents:** Listen for finished referrals and check the referrer's new total (see the example below).
2. **[XaliMenu](https://wiki.xalitoria.com/xali-menu/):**
   - Run actions automatically using the `xalirefer:completed` activator (`role = "referrer" | "referred" | "any"`).
   - Lock GUI reward buttons behind the `xalirefer:min_referrals` check (`amount = 5`, `period = "all"` or any period).
3. **Outgoing webhooks:** Watch for `referral_completed` (includes updated `total`) to grant Discord roles or web store coupons.
4. **Custom Paper plugin:** Listen for finished referrals using the [Public API](Public-API).

#### Example: Tiered Milestones with ConditionalEvents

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

See [Public API](Public-API#conditionalevents-integration) for an example that blocks claims by permission.

> [!NOTE]
> `player_variable: getReferrerPlayer()` is `null` whenever the referrer is offline or on another server when the referral completes. Always use `%referrer%` inside `console_command` so offline referrers still receive their rewards.

## Bonus Referrals

Admins can add or remove bonus points without creating fake referral rows:

- `/refer admin give <player> [amount]` — Adds bonus points (default `1`).
- `/refer admin take <player> [amount]` — Subtracts bonus points (default `1`).
- `/refer admin setbonus <player> <amount>` — Sets the bonus directly (can be `0` or negative).

Rules:

- Bonuses can go negative (like `-1`). `/refer info` and `%xrefer_count_bonus%` show the real bonus number, while the player's ranked total (`referrals + bonus`) never goes below `0`.
- Bonuses have no completion date, so they count **only in `all`**, never in timed periods (`day`, `week`, `month`, `year`, or `rolling_*`).
- Other plugins can listen for or cancel bonus edits through the [Public API](Public-API).

## Weighted Raffles

Run `/refer admin raffle [period]` to draw a random winner where players with more referrals have more tickets:

- Refreshes leaderboards from the database before picking a winner.
- Gives **1 ticket per referral** in `period` (`all` includes bonuses; timed periods count finished referrals in that window only).
- Players with `0` referrals in that period get `0` tickets and cannot win.
- Sends the `raffle_drawn` outgoing webhook if enabled.

## Time-Bounded Leaderboards

Every finished referral saves the exact time it completed. Leaderboards simply count completions inside each window, so counters never need to be wiped.

**File:** `plugins/XaliRefer/config.yml`
```yaml
leaderboard:
  refresh: "5m"                # Reload all 9 leaderboards every 5 minutes
  per-page: 10                 # Rows per page in /refer top and /refer list
  time-zone: "America/Chicago" # Time zone for calendar resets (blank = server default)
  week-starts-on: "monday"     # First day of calendar weeks (monday, sunday, etc.)
```

### Supported Periods

| Period Key | Window | Includes Bonus? |
|---|---|---|
| `day` | Current calendar day (`00:00` to next `00:00` in `leaderboard.time-zone`). | No |
| `week` | Current calendar week starting on `leaderboard.week-starts-on` (default `monday`). | No |
| `month` | Current calendar month (1st at `00:00` to 1st of next month). | No |
| `year` | Current calendar year (Jan 1 at `00:00` to Jan 1 of next year). | No |
| `rolling_day` | Last 24 hours up to now. | No |
| `rolling_week` | Last 7 days up to now. | No |
| `rolling_month` | Last 30 days up to now. | No |
| `rolling_year` | Last 365 days up to now. | No |
| `all` | All completed referrals plus admin bonuses. | **Yes** |

### Ranking, Ties, and Refresh Timing

- **Ranking and ties:** Players with `0` total are skipped. Tied players share the same rank (`1, 1, 3`), sorted alphabetically by username.
- **Refresh schedule:** All 9 leaderboards refresh together every `leaderboard.refresh` (default `5m`), right after midnight in your configured time zone, and right away after any completion, bonus change, removal, restore, or reset.
