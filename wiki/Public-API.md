# XaliRefer Public API

`refer/api` (`net.xalitoria.refer:api`) exposes only JDK and Bukkit types via Bukkit's `ServicesManager`.

```kotlin
val refer = XaliReferApi.get()

// Fast cached standing and leaderboard position (1-based, 0 if unranked)
val standing = refer.getStandingCached(player.uniqueId)
val rank = refer.getPosition(player.uniqueId, "month")

// Complete a referral or grant bonus referrals asynchronously
refer.completeReferral(referredUuid)
refer.addBonus(referrerUuid, referrerName, 1)
```

## Events (`net.xalitoria.refer.event`)

Listen to `ReferralClaimEvent`, `ReferralCompleteEvent`, `ReferralRewardEvent`, etc., keeping in mind that events fire asynchronously.
