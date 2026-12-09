# Placeholders

XaliRefer provides two placeholder systems:
1. **PlaceholderAPI expansion (`%xrefer_...%`)** for scoreboards, holograms, tab lists, chat plugins, XaliMenu items, and ConditionalEvents.
2. **Internal message placeholders (`{...}`)** powered by `SafeFiller` in `plugins/XaliRefer/language/<language>.yml`.

---

## PlaceholderAPI (`%xrefer_...%`)

When **PlaceholderAPI** is installed, XaliRefer automatically registers the persistent expansion with identifier **`xrefer`** (`%xrefer_<key>%`).

> [!NOTE]
> Every placeholder is answered **from memory** and never blocks the region/main thread on database I/O. Per-player caches load on join, update immediately on local changes, and refresh asynchronously in the background when accessed after 15 seconds. Leaderboard placeholders (`position*`, `top_*`) read from the latest in-memory snapshot.

### Player & referral status placeholders

| Placeholder | Returns | Notes |
|---|---|---|
| `%xrefer_address%` | `<name>.<domain>` | The player's shareable referral address. Empty if player name is unavailable. |
| `%xrefer_referrer%` | Referrer username | Name of the player who referred this player; empty if none, removed, or still loading offline. |
| `%xrefer_referrer_address%` | `<referrer>.<domain>` | The referrer's referral address; empty if none. |
| `%xrefer_referrer_ip%` | `<referrer>.<domain>` | Alias of `%xrefer_referrer_address%`. |
| `%xrefer_status%` | `none`, `open`, `done`, or `removed` | Machine-readable state of the player's own referral (empty while loading an uncached offline player). |
| `%xrefer_playtime%` | Whole seconds (integer) | Active seconds counted toward the player's own referral (including live unsaved XaliPlaytime progress for online players), capped at `playtime.requirement`. `0` when not referred or removed; empty while loading offline. |
| `%xrefer_playtime_formatted%` | Formatted duration | Same as `%xrefer_playtime%`, formatted using `words` in the active language file (e.g. `1 hour, 15 minutes`). |
| `%xrefer_required%` | Whole seconds (integer) | Configured `playtime.requirement` in seconds (works with or without a player). |
| `%xrefer_required_formatted%` | Formatted duration | Configured `playtime.requirement` formatted using `words` (works with or without a player). |
| `%xrefer_progress%` | `0` to `100` | Percentage of `playtime.requirement` completed (`0` when not referred or removed, `100` when complete, empty while loading offline). |

### Counts, standings & server totals

| Placeholder | Returns | Notes |
|---|---|---|
| `%xrefer_count%` | Non-negative integer | Player's all-time total (`referrals + bonus`, clamped to `>= 0`). |
| `%xrefer_count_referrals%` | Non-negative integer | Player's completed referrals from players (excluding admin bonus). |
| `%xrefer_count_bonus%` | Signed integer | Player's admin bonus referrals (may be negative). |
| `%xrefer_pending%` | Non-negative integer | Number of players referred by this player who are still playing toward completion. |
| `%xrefer_online_active%` | Non-negative integer | Number of visible online players currently working on an open referral. Respects staff vanish for the requesting player (hides vanished players when requested with no player context, such as a global hologram). |
| `%xrefer_position%` | 1-based rank | Player's place on the all-time leaderboard; empty if unranked (`total <= 0`). |
| `%xrefer_position_<period>%` | 1-based rank | Player's rank in `<period>` (e.g. `%xrefer_position_week%`, `%xrefer_position_rolling_month%`); empty if unranked. |
| `%xrefer_count_<period>%` | Non-negative integer | Referrals completed by the player inside `<period>` (e.g. `%xrefer_count_month%`, `%xrefer_count_rolling_week%`). Returns `0` when none. Bonuses are included only for `all`. |

### Leaderboard placeholders

| Placeholder | Returns | Examples |
|---|---|---|
| `%xrefer_top_<n>_name%` | Player name at rank `n` (1-based) | `%xrefer_top_1_name%` |
| `%xrefer_top_<n>_count%` | Total at rank `n` | `%xrefer_top_1_count%` |
| `%xrefer_top_<n>_position%` | Tie-aware position number at slot `n` | `%xrefer_top_2_position%` |
| `%xrefer_top_<period>_<n>_name%` | Player name at slot `n` for `<period>` | `%xrefer_top_week_1_name%` |
| `%xrefer_top_<period>_<n>_count%` | Count at slot `n` for `<period>` | `%xrefer_top_rolling_month_3_count%` |
| `%xrefer_top_<period>_<n>_position%` | Tie-aware position at slot `n` for `<period>` | `%xrefer_top_day_2_position%` |

All `top_*` placeholders return an empty string when fewer than `n` players are ranked in that period.

### Valid `<period>` values

| Calendar periods | Rolling periods | All-time |
|---|---|---|
| `day`, `week`, `month`, `year` | `rolling_day`, `rolling_week`, `rolling_month`, `rolling_year` | `all` |

---

## Internal message placeholders (`SafeFiller`)

All templates in `plugins/XaliRefer/language/<language>.yml` use named, localized placeholders powered by `SafeFiller` (`com.xalitoria.util.message`). Player-supplied strings are automatically sanitized with `verbatim()` so player names cannot inject MiniMessage tags or legacy color codes.

### Format modifiers

| Syntax | Meaning | Example |
|---|---|---|
| `{name}` | Plain value | `{player}` → `Steve` |
| `{name\|number}` | Locale-formatted number | `{total\|number}` → `1,234` |
| `{name\|plural:one,other}` | Singular/plural word selection | `{amount\|plural:referral,referrals}` |

### Shared pagination placeholders

All paginated views (`top`, `list`, `online`, `pending`, `log`) automatically provide these placeholders to their `header`, entries, `empty`, and optional `footer` lines:

| Placeholder | Value |
|---|---|
| `{previous_page}`, `{current_page}`, `{next_page}`, `{last_page}` | Clamped page numbers for navigation. |
| `{per_page}`, `{elements}` | Page size and total matching entries. |
| `{label}` | Root command label (`xalirefer`). |
| `{command}` | Exact command string without the trailing page number, ready for MiniMessage click actions such as `<click:run_command:'/{command} {next_page}'>&a>></click>`. |

### Section-specific placeholders

| Section in `language/<lang>.yml` | Available placeholders |
|---|---|
| `commands` | `{player}` (`player-not-found`), `{period}` (`unknown-period`), `{reason}` (`reload-failed`). |
| `help` | `{label}` across `header`, `lines`, `admin-lines`, and `footer`. |
| `referral` | `{referrer}`, `{requirement}` (`joined`, `joined-locked`, `switched`); `{referrer}` (`unknown-referrer`, `locked`, `completed`); `{window}` (`too-late`); `{player}`, `{total}` (`completed-referrer`); `{count}`, `{players}` (`completed-while-away`). |
| `info` | Every line (`header`, `address`, `count`, `position`, `pending-count`, `progress`, `referral-done`, `referral-removed`, `no-referral`, `footer`) shares `{player}`, `{address}`, `{total}`, `{referrals}`, `{bonus}`, `{position}`, `{pending}`, `{count}` (alias for `{pending}`), `{referrer}`, `{done}`, `{required}`, `{percent}`, `{label}`, `{command}`. `address-copy` receives `{address}`, `{player}`, `{label}`, `{command}`. |
| `top` | Pagination placeholders plus `{period}`, `{period_key}`, `{label}`; `entry` and `yours` also receive `{position}`, `{player}`, `{count}`, `{referrals}`, `{bonus}`. |
| `list` | Pagination placeholders plus `{player}`, `{referrer}`, `{label}`; `entry` adds `{status}`; `progress` receives `{done}`, `{required}`, `{percent}`. |
| `online` | Pagination placeholders plus `{referrer}`, `{label}`; `entry-open` adds `{player}`, `{referrer}`, `{done}`, `{required}`, `{percent}`; `entry-done` and `entry-removed` add `{player}`, `{referrer}`. |
| `pending` | Pagination placeholders plus `{label}`; `entry` adds `{player}`, `{referrer}`, `{done}`, `{required}`, `{percent}`. |
| `stats` | Every line (`header`, `players`, `referrals`, `online`, `bonus`, `footer`) shares `{players}`, `{total}`, `{referrals_total}`, `{completed}`, `{pending}`, `{removed}`, `{active}`, `{online_total}`, `{bonus}`, `{label}`, `{command}` (note: on the `online` line, `{total}` maps to `online_total`; use `{referrals_total}` for all referrals). |
| `admin` | `{player}`, `{amount}`, `{bonus}`, `{total}` (`given`, `taken`, `bonus-set`); `{player}`, `{referrer}` (`set-created`, `set-switched`, `set-same`); `{player}` (`redeemed`, `not-referred`, `already-redeemed`, `referral-removed`, `raffle`, `reset-done`, `reset-none`); `{period}`, `{player}` (`raffle-period`); `{menus}` (`menus-reset`); `{menu}`, `{available}` (`menus-unknown`). |
| `log` | Pagination placeholders plus `{player}`, `{address}`, `{label}`; `player-entry` adds `{address}`, `{first}`, `{last}`; `account-entry` adds `{player}`, `{last}`, `{status}`; `alt-entry` adds `{player}`, `{last}`, `{status}`, `{addresses}`; `status-open` uses `{done}`, `{required}`; `status-done` uses `{time}`, `{played}`; `status-removed` uses `{by}`, `{time}`. |

---

## XaliMenu catalog & activator placeholders

When **XaliMenu** is installed, XaliRefer registers these non-blocking catalogs and activator values (remember XaliMenu passes catalog values through `verbatim()`, stripping raw color codes):

| XaliMenu extension | Values provided |
|---|---|
| Catalog `xalirefer:referrals` | `{name}`, `{uuid}`, `{status}`, `{progress}`, `{playtime}`, `{required}`, `{state}` (`open`/`done`/`removed`), `{online}` (`yes`/`no`, vanish-aware). |
| Catalog `xalirefer:top` (setting `period`, default `all`) | `{position}`, `{name}`, `{uuid}`, `{count}`, `{referrals}`, `{bonus}`. |
| Catalog `xalirefer:online` (setting `include-all`, default `false`) | `{name}`, `{uuid}`, `{referrer}`, `{status}`, `{progress}`, `{playtime}`, `{required}`, `{state}` (vanish-aware). |
| Activator `xalirefer:completed` (setting `role = "referrer"\|"referred"\|"any"`) | `role`, `player`, `player_uuid`, `referrer`, `referrer_uuid`, `total`. |
