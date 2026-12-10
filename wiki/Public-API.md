# Public API

`net.xalitoria.refer:api` provides a clean Java/Bukkit API and async Bukkit events for Paper and Folia plugins. Every interface and event uses standard **Java, Bukkit, and `net.xalitoria.refer` types only**, so it works smoothly with both Java plugins and Kotlin plugins.

## Adding the API Dependency

Add `net.xalitoria.refer:api` as `compileOnly` (Gradle) or `provided` (Maven) from `https://maven.xali.host/releases`, and list `XaliRefer` in `paper-plugin.yml` or `plugin.yml`.

### Gradle (Kotlin DSL)

**File:** `build.gradle.kts`
```kotlin
repositories {
    maven("https://maven.xali.host/releases")
}

dependencies {
    compileOnly("net.xalitoria.refer:api:0.7.4")
}
```

### Maven

**File:** `pom.xml`
```xml
<repositories>
    <repository>
        <id>xali-releases</id>
        <url>https://maven.xali.host/releases</url>
    </repository>
</repositories>

<dependencies>
    <dependency>
        <groupId>net.xalitoria.refer</groupId>
        <artifactId>api</artifactId>
        <version>0.7.4</version>
        <scope>provided</scope>
    </dependency>
</dependencies>
```

### Plugin Dependency

**File:** `paper-plugin.yml`
```yaml
dependencies:
  server:
    XaliRefer:
      load: BEFORE
      required: true # Change to false if XaliRefer is optional
```

> [!TIP]
> For optional hooks (`required: false`), check `Bukkit.getPluginManager().isPluginEnabled("XaliRefer")` before loading your hook class or calling `XaliReferApi.get()`.

## `XaliReferApi` Reference

Get the active API instance from Bukkit's `ServicesManager`:

```kotlin
val api = XaliReferApi.get() // throws IllegalStateException if XaliRefer is not enabled
```

```java
XaliReferApi api = XaliReferApi.get();
```

### Methods

| Method | Return Type | Threading and Behavior |
|---|---|---|
| `getStandingCached(UUID player)` | `ReferralStanding` | Instant and safe on any thread. Falls back to the leaderboard or zeros (with blank `playerName`) while loading in the background. |
| `getStanding(UUID player)` | `CompletableFuture<ReferralStanding>` | Loads standing from the database asynchronously and updates the cache. |
| `getReferralCached(UUID player)` | `ReferralRecord?` | Instant and safe on any thread. Returns the cached referral record, or `null` if uncached or not referred. `referredName` is `""` when the player is offline. |
| `getReferral(UUID player)` | `CompletableFuture<ReferralRecord?>` | Loads the player's referral record asynchronously (`null` if none). |
| `getPosition(UUID player)` | `Int` | Instant; 1-based all-time rank, or `0` if unranked. |
| `getPosition(UUID player, String period)` | `Int` | Instant; 1-based rank in `period` (`day`, `week`, `month`, `year`, `rolling_*`, `all`; unknown keys default to `all`), or `0` if unranked. |
| `getLeaderboard(String period)` | `List<ReferralStanding>` | Instant; current ranked list for `period` (`all` if unknown). |
| `getOnlineReferrals(Player? viewer, Boolean includeAll)` | `List<OnlineReferral>` | Instant; online referred players visible to `viewer` (pass `null` to hide vanished staff). `includeAll = false` returns open referrals only. |
| `getReferralAddress(String playerName)` | `String` | Returns `<playerName>.<domain>` using the active `domain` setting. |
| `completeReferral(UUID referred)` | `CompletableFuture<Boolean>` | Completes `referred`'s open referral asynchronously (`source = "api"`). Returns `true` if this call completed it. |
| `addBonus(UUID player, String playerName, Int amount)` | `CompletableFuture<Int>` | Changes `player`'s bonus by `amount` (negative subtracts; `source = "api"`). Returns the updated bonus, or the **cached** bonus if canceled (`0` if uncached and unranked — not necessarily the live database value). Passing a blank `playerName` preserves an existing stored name, but always pass a real username when known (new rows store it, and `completion.commands` uses the stored name and skips blank names). |

## Data Models (`net.xalitoria.refer`)

### `ReferralStanding`

| Property / Getter | Type | Meaning |
|---|---|---|
| `playerUuid` / `getPlayerUuid()` | `UUID` | Player UUID. |
| `playerName` / `getPlayerName()` | `String` | Latest known username. |
| `referrals` / `getReferrals()` | `Int` | Completed referrals from players. |
| `bonus` / `getBonus()` | `Int` | Signed admin bonus adjustment. |
| `total` / `getTotal()` | `Int` | Ranked total (`referrals + bonus`, never below `0`). |

### `ReferralRecord`

| Property / Getter | Type | Meaning |
|---|---|---|
| `referredUuid` / `getReferredUuid()` | `UUID` | Referred player's UUID. |
| `referredName` / `getReferredName()` | `String` | Referred player's name (`""` from `getReferralCached` when the player is offline). |
| `referrerUuid` / `getReferrerUuid()` | `UUID` | Referrer's UUID. |
| `referrerName` / `getReferrerName()` | `String` | Referrer's name. |
| `createdAt` / `getCreatedAt()` | `Instant` | When the referral was claimed. |
| `playtimeMillis` / `getPlaytimeMillis()` | `Long` | Saved active playtime in milliseconds. |
| `redeemedAt` / `getRedeemedAt()` | `Instant?` | When it completed (`null` while open). |
| `removedAt` / `getRemovedAt()` | `Instant?` | When staff removed it (`null` if not removed). |
| `removedBy` / `getRemovedBy()` | `String?` | Staff name or console that removed it. |
| `isRedeemed` / `isRedeemed()` | `Boolean` | `redeemedAt != null`. |
| `isRemoved` / `isRemoved()` | `Boolean` | `removedAt != null`. |
| `isOpen` / `isOpen()` | `Boolean` | `!isRedeemed && !isRemoved && referredUuid != referrerUuid`. |

### `OnlineReferral`

| Property / Getter | Type | Meaning |
|---|---|---|
| `playerUuid` / `getPlayerUuid()` | `UUID` | Online referred player's UUID. |
| `playerName` / `getPlayerName()` | `String` | Online referred player's name. |
| `referrerUuid` / `getReferrerUuid()` | `UUID` | Referrer's UUID. |
| `referrerName` / `getReferrerName()` | `String` | Referrer's name. |
| `playtimeMillis` / `getPlaytimeMillis()` | `Long` | Live active playtime (saved + pending unsaved XaliPlaytime). |
| `requiredMillis` / `getRequiredMillis()` | `Long` | Required active playtime in milliseconds. |
| `progressPercent` / `getProgressPercent()` | `Int` | Completion percentage (`0`–`100`). |
| `isRedeemed` / `isRedeemed()` | `Boolean` | Whether completed. |
| `isRemoved` / `isRemoved()` | `Boolean` | Whether removed by staff. |
| `isOpen` / `isOpen()` | `Boolean` | `!isRedeemed && !isRemoved`. |

## Async Bukkit Events (`net.xalitoria.refer.event`)

> [!IMPORTANT]
> **All XaliRefer events fire asynchronously (`Event(true)`)** on background threads. Never modify blocks, entities, or inventories directly inside an event listener — hop to the player's scheduler (`player.scheduler.run(...)`) or Folia's global region scheduler first.

All 7 events extend `ReferEvent` (`getPlayer()`, `getPlayerUuid()`, `getPlayerName()`) and expose static `getHandlerList()`. Cancelable events extend `CancellableReferEvent` (`getCancelReason()`, `setCancelReason(String?)`; setting an empty reason hides the default cancel message).

| Event | Can Cancel? | When Fired | Extra Getters |
|---|---|---|---|
| `ReferralClaimEvent` | Yes | Before a player claims or switches a referral (join, `/refer admin set`, webhook). | `getReferrerUuid()`, `getReferrerName()`, `getHost()`, `isSwitch()`, `getPreviousReferrerUuid()`, `getPreviousReferrerName()`, `getSource()` |
| `ReferralCompleteEvent` | Yes | Before an open referral finishes (`playtime`, `admin`, `restore`, `api`, `webhook`). | `getReferredPlayer()`, `getReferrerPlayer()`, `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getPlaytimeMillis()`, `getSource()` |
| `ReferralCompletedEvent` | **No** | After completion is saved and totals are updated. | Same as `ReferralCompleteEvent` plus `getReferrerTotal()` |
| `ReferralRemoveEvent` | Yes | Before staff removes a referral (`/refer admin log remove`, webhook). | `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getRemovedBy()` |
| `ReferralRestoreEvent` | Yes | Before restoring a removed referral (`/refer admin log restore`, webhook). | `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()` |
| `ReferralResetEvent` | Yes | Before deleting a referral record (`/refer admin reset`, webhook). | `getReferredUuid()`, `getReferredName()`, `getReferrerUuid()`, `getReferrerName()`, `getResetBy()` |
| `ReferralBonusChangeEvent` | Yes | Before a player's bonus changes (`/refer admin give\|take\|setbonus`, API, webhook). | `getOldBonus()`, `getNewBonus()`, `getDelta()`, `getSource()` |

> [!NOTE]
> On `ReferralCompleteEvent` and `ReferralCompletedEvent`, `getPlayer()` returns `referredPlayer` if online, otherwise `referrerPlayer` (or `null` if neither is online on that server).

## Code Examples

Both examples below show the same Folia-safe workflow: reading cached standing and monthly rank, adding a bonus point asynchronously, canceling blocked claims, and rewarding the referrer at 5 referrals.

> [!NOTE]
> Always pass a real non-blank username to `addBonus` (for example `player.name`) instead of `getStandingCached(uuid).playerName`, which can be `""` when uncached and unranked. If you only have an offline `UUID`, resolve the player first with `api.getStanding(uuid)` and guard against blank names — `completion.commands`, events, and webhooks rely on the passed/stored name (blank names preserve an existing database row, while `completion.commands` skips blank names).

### Kotlin

**File:** `ReferIntegration.kt`
```kotlin
import net.xalitoria.refer.XaliReferApi
import net.xalitoria.refer.event.ReferralClaimEvent
import net.xalitoria.refer.event.ReferralCompletedEvent
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin

class ReferIntegration(private val plugin: Plugin) : Listener {

    fun checkAndReward(player: Player) {
        val api = XaliReferApi.get()
        val uuid = player.uniqueId
        val name = player.name
        if (name.isBlank()) return

        // Non-blocking memory lookups (safe on any thread)
        val standing = api.getStandingCached(uuid)
        val monthlyRank = api.getPosition(uuid, "month")
        val rankText = if (monthlyRank > 0) "#$monthlyRank" else "unranked"
        plugin.logger.info("$name: ${standing.total} total (month: $rankText)")

        // Async database update (pass a known non-blank name, not cached standing.playerName)
        api.addBonus(uuid, name, 1).thenAccept { newBonus ->
            plugin.logger.info("New bonus: $newBonus")
        }
    }

    @EventHandler
    fun onClaim(event: ReferralClaimEvent) {
        if (event.host.startsWith("blocked.")) {
            event.isCancelled = true
            event.setCancelReason("That referral address is not eligible.")
        }
    }

    @EventHandler
    fun onCompleted(event: ReferralCompletedEvent) {
        if (event.referrerTotal == 5) {
            val referrer = event.referrerPlayer ?: return
            // Folia-safe: run player actions on the player's entity scheduler
            referrer.scheduler.run(plugin, { _ ->
                referrer.giveExpLevels(10)
            }, null)
        }
    }
}
```

### Java

**File:** `ReferIntegration.java`
```java
import net.xalitoria.refer.ReferralStanding;
import net.xalitoria.refer.XaliReferApi;
import net.xalitoria.refer.event.ReferralClaimEvent;
import net.xalitoria.refer.event.ReferralCompletedEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

public final class ReferIntegration implements Listener {
    private final Plugin plugin;

    public ReferIntegration(Plugin plugin) {
        this.plugin = plugin;
    }

    public void checkAndReward(Player player) {
        XaliReferApi api = XaliReferApi.get();
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        if (name.isBlank()) return;

        // Non-blocking memory lookups (safe on any thread)
        ReferralStanding standing = api.getStandingCached(uuid);
        int monthlyRank = api.getPosition(uuid, "month");
        String rankText = monthlyRank > 0 ? "#" + monthlyRank : "unranked";
        plugin.getLogger().info(name + ": " + standing.getTotal() + " total (month: " + rankText + ")");

        // Async database update (pass a known non-blank name, not cached standing.getPlayerName())
        api.addBonus(uuid, name, 1).thenAccept(newBonus ->
            plugin.getLogger().info("New bonus: " + newBonus)
        );
    }

    @EventHandler
    public void onClaim(ReferralClaimEvent event) {
        if (event.getHost().startsWith("blocked.")) {
            event.setCancelled(true);
            event.setCancelReason("That referral address is not eligible.");
        }
    }

    @EventHandler
    public void onCompleted(ReferralCompletedEvent event) {
        if (event.getReferrerTotal() == 5) {
            Player referrer = event.getReferrerPlayer();
            if (referrer != null) {
                // Folia-safe: run player actions on the player's entity scheduler
                referrer.getScheduler().run(plugin, task -> {
                    referrer.giveExpLevels(10);
                }, null);
            }
        }
    }
}
```

## ConditionalEvents Integration

Because every event exposes `getPlayer()` and static `getHandlerList()`, **ConditionalEvents** hooks right into XaliRefer using `type: custom`:

**File:** `plugins/ConditionalEvents/config.yml`
```yaml
Events:
  referral_milestone_5:
    type: custom
    custom_event_data:
      event: net.xalitoria.refer.event.ReferralCompletedEvent
      player_variable: getReferrerPlayer()
      variables_to_capture:
        - "%referred%;getReferredName()"
        - "%referrer%;getReferrerName()"
        - "%total%;getReferrerTotal()"
    conditions:
      - "%total% == 5"
    actions:
      default:
        - "console_command: broadcast &d%referrer% &fjust reached &d5 referrals &fthanks to &d%referred%&f!"

  block_claim_with_permission:
    type: custom
    custom_event_data:
      event: net.xalitoria.refer.event.ReferralClaimEvent
      player_variable: getPlayer()
      variables_to_capture:
        - "%referrer%;getReferrerName()"
    conditions:
      - "%player_has_permission_server.norefer% == yes"
    actions:
      default:
        - "cancel_event: true"
        - "message: &cYou are not eligible to claim a referral."
```

> [!NOTE]
> `getReferrerPlayer()` returns `null` whenever the referrer is offline (or on another server) at the moment the referral completes. Offline completions will not supply a target player, so prefer captured variables like `%referrer%` with `console_command` (or check how ConditionalEvents handles `null` players for your event).
