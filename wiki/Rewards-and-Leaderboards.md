# Rewards and Leaderboards

This page explains how a referral progresses from initial join to completion, how to award standard and milestone rewards, how bonus referrals and raffles work, and how time-bounded leaderboards calculate rankings.

## Referral lifecycle

Every referral moves through four stages:

### 1. Claim

When a player connects through `<referrer>.<domain>` (or an admin runs `/refer admin set <player> <referrer>`):

1. XaliRefer extracts `<referrer>` and ignores reserved subdomains (`referral.reserved`, default `www`, `play`, `mc`).
2. Self-referrals (matching username or UUID) are rejected with `referral.self`.
3. XaliRefer resolves the referrer from `<prefix>player`, falling back to Paper's cached offline players (`hasPlayedBefore()`) for players who last joined before XaliRefer was installed. Unknown names receive `referral.unknown-referrer`.
4. Existing referral state is checked:
   - **Same referrer**: silently ignored.
   - **Already completed**: rejected with `referral.already-completed` (a player can only complete one referral).
   - **Previously removed by staff**: rejected with `referral.already-referred`.
   - **Open referral by someone else**:
     - If `referral.lock-in: true` (default): rejected with `referral.locked`.
     - If `referral.lock-in: false`: switches to the new referrer and **resets accumulated referral playtime to `0`**.
5. For a brand-new claim, XaliRefer checks `referral.window` (default `1d`) against the earliest of `player.firstPlayed` and `player.first_seen`. If older than the window (and `referral.window` is not `0s`), the claim is rejected with `referral.too-late`.
6. `ReferralClaimEvent` fires asynchronously. If not canceled, the claim is saved to `<prefix>referral`, the player is notified, and Redis / outgoing webhooks (`referral_claimed` or `referral_switched`) are emitted.

### 2. Active playtime accumulation

XaliRefer subscribes to [XaliPlaytime](https://github.com/Xalitoria/xali-playtime/wiki)'s `PlaytimeListener`. Every time XaliPlaytime flushes active time (every `counting.save-interval`—1 minute by default—and on quit), XaliRefer adds those milliseconds directly in the database (`playtime = playtime + millis`) so progress across multiple servers sharing a database is never overwritten or lost.

- **AFK protection**: AFK timeouts and AFK-machine detection are handled entirely by XaliPlaytime.
- **Live display**: `/refer`, `/refer list`, `/refer admin online`, menus, and PlaceholderAPI add `XaliPlaytimeApi.pendingActive(uuid)` to the saved total, so players see their progress tick up smoothly without waiting for the next save.
- **Removed referrals**: A soft-removed referral earns no further playtime and cannot complete until restored.

### 3. Completion

Once accumulated active playtime reaches `playtime.requirement` (default `2h`), or an admin triggers `/refer admin redeem <player>` (or `XaliReferApi.completeReferral` / incoming webhook `redeem`):

1. `ReferralCompleteEvent` fires asynchronously (cancellable).
2. XaliRefer runs a guarded atomic `UPDATE` (`WHERE redeemed IS NULL AND removed IS NULL ...`), guaranteeing the referral completes **at most once** even on a multi-server network.
3. The completion timestamp (`redeemed`, UTC epoch ms) is saved, caches update, and both players are notified:
   - The referred player receives `referral.completed`.
   - If the referrer is online on the same server, they receive `referral.completed-referrer` and the referral is marked `announced = true`.
   - If Redis is enabled and the referrer is online on **another** server, that server atomically claims the announcement and notifies them immediately.
   - If the referrer is offline, they receive `referral.completed-while-away` on their next join.
4. `ReferralCompletedEvent` fires asynchronously.
5. XaliMenu's `xalirefer:completed` activator fires for whichever participants are online on that server.
6. Every command in `completion.commands` executes from console on the server where completion occurred.
7. Leaderboards refresh, Redis publishes `COMPLETED`, and outgoing webhooks emit `referral_completed`.

---

## Reward delivery

### Standard per-completion rewards

Configure `completion.commands` in `config.yml` to reward the referrer, the referred player, or both:

```yaml
completion:
  commands:
    - "eco give {referrer} 500"
    - "eco give {player} 250"
    - "lp user {referrer} parent addtemp supporter 7d"
```

Available command placeholders:

| Placeholder | Value |
|---|---|
| `{player}` | Referred player's username (sanitized of whitespace and control characters). |
| `{player_uuid}` | Referred player's dashed UUID. |
| `{referrer}` | Referrer's username (sanitized of whitespace and control characters). |
| `{referrer_uuid}` | Referrer's dashed UUID. |

> [!TIP]
> If you also run **XaliRedeem**, you can grant claimable vouchers from `completion.commands` so offline referrers can redeem items or currency at their convenience.

### Milestone & tiered rewards

XaliRefer intentionally keeps `config.yml` focused on per-completion commands. For tiered or milestone rewards (for example, extra bonuses at 5, 10, or 25 referrals), use one of these built-in integrations:

1. **ConditionalEvents** (recommended for command-based milestones): Listen to `net.xalitoria.refer.event.ReferralCompletedEvent` and check `getReferrerTotal()`. See the complete example in [Public API](Public-API#conditionalevents-integration).
2. **XaliMenu**:
   - Trigger reward menus or messages via the `xalirefer:completed` activator (`role = "referrer" | "referred" | "any"`, providing `{total}`, `{player}`, `{referrer}`).
   - Gate claimable milestone buttons in a GUI with the `xalirefer:min_referrals` condition (`amount = 5`, `period = "all"` or any period key).
3. **Outgoing webhooks**: Listen for `referral_completed`, which includes the referrer's updated `total`, and trigger Discord roles or webstore coupons externally.
4. **Custom Paper plugin**: Listen to `ReferralCompletedEvent` via `refer/api` and inspect `event.referrerTotal`.

---

## Bonus referrals

Administrators can adjust a player's referral total without fabricating fake player records:

- `/refer admin give <player> [amount]` — adds bonus points (default `1`).
- `/refer admin take <player> [amount]` — subtracts bonus points (default `1`).
- `/refer admin setbonus <player> <amount>` — sets the bonus directly (may be `0` or negative).

Important rules for bonuses:
- A bonus can go **negative** (for example, `-1` to offset a disputed referral). `/refer info` and `%xrefer_count_bonus%` display the signed bonus, while the ranked total (`referrals + bonus`) is clamped to at least `0`.
- Bonuses have **no timestamp**, so they apply **only to the all-time (`all`) total and leaderboard**, never to calendar or rolling period leaderboards (`day`, `week`, `month`, `year`, `rolling_*`).
- Every bonus change fires the cancellable `ReferralBonusChangeEvent`.

---

## Weighted raffles

Run `/refer admin raffle [period]` to draw a random winner from the leaderboard:

- XaliRefer refreshes the leaderboards from the database first so the draw reflects current totals.
- Every eligible player receives **one ticket per referral** in the chosen period (all-time `all` includes bonuses; time-bounded periods count completed referrals in that window only).
- Players with `0` referrals in that period receive `0` tickets and cannot win.
- If outgoing webhooks are enabled, `raffle_drawn` is dispatched with the winner and period.

---

## Time-bounded leaderboards

XaliRefer calculates all period leaderboards directly from the `redeemed` UTC timestamp column in `<prefix>referral`. **No counters are ever reset**, so switching time zones or querying any historical window is always consistent.

### Supported periods

| Period key | Window | Includes bonus? |
|---|---|---|
| `day` | Current calendar day (00:00 to next 00:00 in `leaderboard.time-zone`). | No |
| `week` | Current calendar week starting on `leaderboard.week-starts-on` (default `monday`). | No |
| `month` | Current calendar month (1st at 00:00 to 1st of next month). | No |
| `year` | Current calendar year (Jan 1 at 00:00 to Jan 1 of next year). | No |
| `rolling_day` | Rolling last 24 hours ending now. | No |
| `rolling_week` | Rolling last 7 days ending now. | No |
| `rolling_month` | Rolling last 30 days ending now. | No |
| `rolling_year` | Rolling last 365 days ending now. | No |
| `all` | All completed referrals of all time plus admin bonuses. | **Yes** |

### Ranking, ties, and refresh timing

- **Ranking & ties**: Players with `total <= 0` are excluded. Tied totals share the same rank position (`1, 1, 3`), sorted alphabetically by lowercase username within a tie.
- **Refresh schedule**: All 9 period snapshots are loaded together in a single database transaction every `leaderboard.refresh` (default `5m`), automatically at the next midnight boundary (`clock.nextBoundary()`), and immediately after any local or Redis-replicated completion, bonus edit, removal, restore, or reset.
- **Clock settings**: Configure `leaderboard.time-zone` (IANA ID, e.g. `America/Chicago` or `UTC`; blank uses the server's JVM time zone) and `leaderboard.week-starts-on` (`monday`, `sunday`, etc.) in `config.yml`.
