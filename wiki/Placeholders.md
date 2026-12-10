# Placeholders

XaliRefer exposes two placeholder systems:
1. **PlaceholderAPI (`%xrefer_...%`)** for scoreboards, TAB, holograms, chat, XaliMenu, and ConditionalEvents.
2. **Internal message placeholders (`{...}`)** via `SafeFiller` in `plugins/XaliRefer/language/<language>.yml`.

---

## PlaceholderAPI (`%xrefer_...%`)

When **PlaceholderAPI** is installed, XaliRefer registers the persistent expansion **`xrefer`** (`%xrefer_<key>%`).

> [!NOTE]
> All placeholders are served **from memory** and never block the server thread on database I/O. Per-player caches load on join, update immediately on local changes, and refresh asynchronously when accessed after 15 seconds. Leaderboard placeholders (`position*`, `top_*`) read from the current in-memory snapshot.

### Usage examples

#### Scoreboard / TAB sidebar

**File:** `plugins/TAB/config.yml` (scoreboard snippet)
```yaml
lines:
  - "&d&lREFERRALS"
  - "&7Address: &f%xrefer_address%"
  - "&7Total: &d%xrefer_count% &8(#%xrefer_position%)"
  - "&7Pending: &e%xrefer_pending%"
  - "&7Progress: &a%xrefer_progress%%"
  - "&8(%xrefer_playtime_formatted% / %xrefer_required_formatted%)"
```

Sample output:
```text
REFERRALS
Address: Steve.example.com
Total: 12 (#3)
Pending: 2
Progress: 62%
(1 hour, 15 minutes / 2 hours)
```

#### Monthly leaderboard hologram

**File:** `plugins/DecentHolograms/holograms/refer-monthly.yml` (lines snippet)
```yaml
lines:
  - "&d&lTop Referrers (This Month)"
  - "&7&m-------------------------"
  - "&6#1 &f%xrefer_top_month_1_name% &7- &d%xrefer_top_month_1_count%"
  - "&f#2 &f%xrefer_top_month_2_name% &7- &d%xrefer_top_month_2_count%"
  - "&c#3 &f%xrefer_top_month_3_name% &7- &d%xrefer_top_month_3_count%"
  - "&7#4 &f%xrefer_top_month_4_name% &7- &d%xrefer_top_month_4_count%"
  - "&7#5 &f%xrefer_top_month_5_name% &7- &d%xrefer_top_month_5_count%"
  - "&7Run &f/refer ip &7for your link"
```

Sample output:
```text
Top Referrers (This Month)
-------------------------
#1 Alice - 14
#2 Bob - 9
#3 Steve - 6
#4 Alex - 4
#5 Sam - 2
Run /refer ip for your link
```

#### Chat hover tooltip

Chat plugin format snippet:
```yaml
hover:
  - "&d%player_name%"
  - "&7Referrals: &f%xrefer_count% &8(#%xrefer_position%)"
  - "&7Referred by: &f%xrefer_referrer%"
```

Sample output:
```text
Steve
Referrals: 12 (#3)
Referred by: Alice
```

---

### Player and referral status

| Placeholder | Returns | Notes |
|---|---|---|
| `%xrefer_address%` | `<name>.<domain>` | Player's shareable referral address. Empty if player name is unavailable. |
| `%xrefer_referrer%` | Referrer username | Name of the player's referrer; empty if none, removed, or loading offline. |
| `%xrefer_referrer_address%` | `<referrer>.<domain>` | Referrer's referral address; empty if none. |
| `%xrefer_referrer_ip%` | `<referrer>.<domain>` | Alias of `%xrefer_referrer_address%`. |
| `%xrefer_status%` | `none`, `open`, `done`, or `removed` | State of the player's own referral (empty while loading an uncached offline player). |
| `%xrefer_playtime%` | Whole seconds (integer) | Active seconds toward the player's referral (includes unsaved XaliPlaytime progress for online players), capped at `playtime.requirement`. `0` if none/removed; empty while loading offline. |
| `%xrefer_playtime_formatted%` | Formatted duration | `%xrefer_playtime%` formatted using `words` from the active language file (e.g. `1 hour, 15 minutes`). |
| `%xrefer_required%` | Whole seconds (integer) | Configured `playtime.requirement` in seconds (works with or without a player). |
| `%xrefer_required_formatted%` | Formatted duration | Configured `playtime.requirement` formatted using `words` (works with or without a player). |
| `%xrefer_progress%` | `0` to `100` | Percentage of `playtime.requirement` completed (`0` when not referred or removed, `100` when complete, empty while loading offline). |

### Counts, standings, and server totals

| Placeholder | Returns | Notes |
|---|---|---|
| `%xrefer_count%` | Non-negative integer | All-time total (`referrals + bonus`, clamped to `>= 0`). |
| `%xrefer_count_referrals%` | Non-negative integer | Completed player referrals (excluding admin bonus). |
| `%xrefer_count_bonus%` | Signed integer | Admin bonus referrals (may be negative). |
| `%xrefer_pending%` | Non-negative integer | Players referred by this player who have not yet completed. |
| `%xrefer_online_active%` | Non-negative integer | Visible online players with an open referral. Vanish-aware for the requesting player (hides vanished players when requested with no player context). |
| `%xrefer_position%` | 1-based rank | All-time leaderboard rank; empty if unranked (`total <= 0`). |
| `%xrefer_position_<period>%` | 1-based rank | Rank in `<period>` (e.g. `%xrefer_position_week%`, `%xrefer_position_rolling_month%`); empty if unranked. |
| `%xrefer_count_<period>%` | Non-negative integer | Referrals completed inside `<period>` (e.g. `%xrefer_count_month%`, `%xrefer_count_rolling_week%`). Returns `0` when none. Bonuses apply only to `all`. |

### Leaderboard slots

| Placeholder | Returns | Examples |
|---|---|---|
| `%xrefer_top_<n>_name%` | Player name at slot `n` (1-based) | `%xrefer_top_1_name%` |
| `%xrefer_top_<n>_count%` | Total at slot `n` | `%xrefer_top_1_count%` |
| `%xrefer_top_<n>_position%` | Tie-aware rank at slot `n` | `%xrefer_top_2_position%` |
| `%xrefer_top_<period>_<n>_name%` | Player name at slot `n` for `<period>` | `%xrefer_top_week_1_name%` |
| `%xrefer_top_<period>_<n>_count%` | Count at slot `n` for `<period>` | `%xrefer_top_rolling_month_3_count%` |
| `%xrefer_top_<period>_<n>_position%` | Tie-aware rank at slot `n` for `<period>` | `%xrefer_top_day_2_position%` |

`top_*` placeholders return an empty string when fewer than `n` players are ranked in that period.

### Valid `<period>` values

| Calendar | Rolling | All-time |
|---|---|---|
| `day`, `week`, `month`, `year` | `rolling_day`, `rolling_week`, `rolling_month`, `rolling_year` | `all` |

---

## Internal message placeholders

Templates in `plugins/XaliRefer/language/<language>.yml` use `SafeFiller` (`com.xalitoria.util.message`). Player-supplied values are passed through `verbatim()` so usernames cannot inject MiniMessage tags or legacy color codes.

### Format modifiers

| Syntax | Meaning | Example |
|---|---|---|
| `{name}` | Plain value | `{player}` → `Steve` |
| `{name\|number}` | Locale-formatted number | `{total\|number}` → `1,234` |
| `{name\|plural:one,other}` | Singular/plural word selection | `{amount\|plural:referral,referrals}` |

### Pagination placeholders

Paginated views (`top`, `list`, `online`, `pending`, `log`) pass these placeholders to `header`, entries, `empty`, and `footer`:

| Placeholder | Value |
|---|---|
| `{previous_page}`, `{current_page}`, `{next_page}`, `{last_page}` | Clamped page numbers. |
| `{per_page}`, `{elements}` | Page size and total matching entries. |
| `{label}` | Root command label (`xalirefer`). |
| `{command}` | Command without trailing page number, e.g. `<click:run_command:'/{command} {next_page}'>&a>></click>`. |

### Section placeholders

| Section in `language/<lang>.yml` | Placeholders |
|---|---|
| `commands` | `{player}` (`player-not-found`), `{period}` (`unknown-period`), `{reason}` (`reload-failed`). |
| `help` | `{label}` across `header`, `lines`, `admin-lines`, and `footer`. |
| `referral` | `{referrer}`, `{requirement}` (`joined`, `joined-locked`, `switched`); `{referrer}` (`unknown-referrer`, `locked`, `completed`); `{window}` (`too-late`); `{player}`, `{total}` (`completed-referrer`); `{count}`, `{players}` (`completed-while-away`). |
| `info` | All lines (`header`, `address`, `count`, `position`, `pending-count`, `progress`, `referral-done`, `referral-removed`, `no-referral`, `footer`) receive `{player}`, `{address}`, `{total}`, `{referrals}`, `{bonus}`, `{position}`, `{pending}`, `{count}` (alias for `{pending}`), `{referrer}`, `{done}`, `{required}`, `{percent}`, `{label}`, `{command}`. `address-copy` receives `{address}`, `{player}`, `{label}`, `{command}`. |
| `top` | Pagination placeholders plus `{period}`, `{period_key}`, `{label}`; `entry` and `yours` add `{position}`, `{player}`, `{count}`, `{referrals}`, `{bonus}`. |
| `list` | Pagination placeholders plus `{player}`, `{referrer}`, `{label}`; `entry` adds `{status}`; `progress` receives `{done}`, `{required}`, `{percent}`. |
| `online` | Pagination placeholders plus `{referrer}`, `{label}`; `entry-open` adds `{player}`, `{referrer}`, `{done}`, `{required}`, `{percent}`; `entry-done` and `entry-removed` add `{player}`, `{referrer}`. |
| `pending` | Pagination placeholders plus `{label}`; `entry` adds `{player}`, `{referrer}`, `{done}`, `{required}`, `{percent}`. |
| `stats` | All lines (`header`, `players`, `referrals`, `online`, `bonus`, `footer`) receive `{players}`, `{total}`, `{referrals_total}`, `{completed}`, `{pending}`, `{removed}`, `{active}`, `{online_total}`, `{bonus}`, `{label}`, `{command}` (on `online`, `{total}` maps to `online_total`; use `{referrals_total}` for all referrals). |
| `admin` | `{player}`, `{amount}`, `{bonus}`, `{total}` (`given`, `taken`, `bonus-set`); `{player}`, `{referrer}` (`set-created`, `set-switched`, `set-same`); `{player}` (`redeemed`, `not-referred`, `already-redeemed`, `referral-removed`, `raffle`, `reset-done`, `reset-none`); `{period}`, `{player}` (`raffle-period`); `{menus}` (`menus-reset`); `{menu}`, `{available}` (`menus-unknown`). |
| `log` | Pagination placeholders plus `{player}`, `{address}`, `{label}`; `player-entry` adds `{address}`, `{first}`, `{last}`; `account-entry` adds `{player}`, `{last}`, `{status}`; `alt-entry` adds `{player}`, `{last}`, `{status}`, `{addresses}`; `status-open` uses `{done}`, `{required}`; `status-done` uses `{time}`, `{played}`; `status-removed` uses `{by}`, `{time}`. |

---

## XaliMenu catalog and activator placeholders

When **XaliMenu** is installed, XaliRefer registers these non-blocking catalogs and activator values (XaliMenu passes catalog values through `verbatim()`, stripping raw color codes):

| XaliMenu extension | Values |
|---|---|
| Catalog `xalirefer:referrals` | `{name}`, `{uuid}`, `{status}`, `{progress}`, `{playtime}`, `{required}`, `{state}` (`open`/`done`/`removed`), `{online}` (`yes`/`no`, vanish-aware). |
| Catalog `xalirefer:top` (setting `period`, default `all`) | `{position}`, `{name}`, `{uuid}`, `{count}`, `{referrals}`, `{bonus}`. |
| Catalog `xalirefer:online` (setting `include-all`, default `false`) | `{name}`, `{uuid}`, `{referrer}`, `{status}`, `{progress}`, `{playtime}`, `{required}`, `{state}` (vanish-aware). |
| Activator `xalirefer:completed` (setting `role = "referrer"\|"referred"\|"any"`) | `role`, `player`, `player_uuid`, `referrer`, `referrer_uuid`, `total`. |
