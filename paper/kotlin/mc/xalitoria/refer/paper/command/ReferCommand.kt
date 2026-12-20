package mc.xalitoria.refer.paper.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.ArgumentBuilder
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.builder.RequiredArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.xalitoria.util.paper.suggestMatching
import com.xalitoria.util.strings.PageMeta
import com.xalitoria.util.strings.Pager
import com.xalitoria.util.message.fail
import com.xalitoria.util.message.pass
import com.xalitoria.util.message.send
import com.xalitoria.util.time.Period
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands.argument
import io.papermc.paper.command.brigadier.Commands.literal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mc.xalitoria.refer.paper.ReferRuntime
import mc.xalitoria.refer.paper.XaliRefer.Companion.debug
import mc.xalitoria.refer.paper.data.config.MessageConfig.Info
import mc.xalitoria.refer.paper.data.config.MessageConfig.Log
import mc.xalitoria.refer.paper.data.config.MessageConfig.Online
import mc.xalitoria.refer.paper.data.config.MessageConfig.Pending
import mc.xalitoria.refer.paper.data.config.MessageConfig.ReferList
import mc.xalitoria.refer.paper.data.config.MessageConfig.Stats
import mc.xalitoria.refer.paper.data.config.MessageConfig.Top
import mc.xalitoria.refer.paper.data.constants.Permissions
import mc.xalitoria.refer.paper.data.db.repository.IpRepository
import mc.xalitoria.refer.paper.data.db.repository.PlayerRepository
import mc.xalitoria.refer.paper.data.db.repository.ReferralRepository
import mc.xalitoria.refer.paper.data.model.Profile
import mc.xalitoria.refer.paper.data.model.Referral
import mc.xalitoria.refer.paper.external.ShippedMenus
import mc.xalitoria.refer.paper.service.BonusOutcome
import mc.xalitoria.refer.paper.service.CompleteOutcome
import mc.xalitoria.refer.paper.service.RaffleOutcome
import mc.xalitoria.refer.paper.service.ResetOutcome
import mc.xalitoria.refer.paper.service.ReviewOutcome
import mc.xalitoria.refer.paper.service.SetOutcome
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * `/xalirefer`, also `/refer`: what a player sees of their referrals, and the admin commands. Everything that reads the
 * database runs off the region thread and answers when it has the result.
 */
class ReferCommand(private val runtime: ReferRuntime) {
    val label = "xalirefer"
    val aliases = ["refer", "xrefer", "referral", "xreferral", "ref", "xref", "xalireferral"]
    val description = "Referrals: share your address, see how your referrals are doing"

    private companion object {
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
    }

    private val msg get() = runtime.messages
    private val service get() = runtime.service
    private val filler get() = service.filler()

    private fun <T : ArgumentBuilder<CommandSourceStack, T>> T.executor(
        block: CommandContext<CommandSourceStack>.(CommandSender) -> Unit,
    ): T = executes { context ->
        val sender = context.source.sender
        try {
            context.block(sender)
        } catch (e: Exception) {
            runtime.log.fail("Failed to run a command of ${sender.name}", e)
            sender fail msg.commands.unexpectedError
        }
        Command.SINGLE_SUCCESS
    }

    fun builder(): LiteralArgumentBuilder<CommandSourceStack> = literal(label)
        .requires { it.sender.hasPermission(Permissions.USE) }
        .executor { sender ->
            if (sender is Player && runtime.config.data.menu.enabled && runtime.config.data.menu.openOnRoot) {
                if (runtime.menu?.openMain(sender) == true) return@executor
            }
            self(sender)
        }
        .then(literal("help").executor { sendLine(it, msg.help.render(filler, label, it.hasPermission(Permissions.ADMIN))) })
        .then(literal("ip").executor { sender ->
            withSelf(sender) { player -> sendLine(sender, msg.info.addressCopy(filler, address(player.name), player.name, label, "$label ip")) }
        })
        .then(literal("menu")
            .executor { openMenu(it, top = false) }
            .then(literal("top").executor { openMenu(it, top = true) })
        )
        .then(literal("info")
            .executor { self(it) }
            .then(playerArgument().executor { info(it, getArgument("player", String::class.java)) })
        )
        .then(literal("top")
            .executor { top(it, Period.ALL, 1) }
            .then(page().executor { top(it, Period.ALL, getArgument("page", Int::class.java)) })
            .then(periodArgument()
                .executor { top(it, periodOf(this), 1) }
                .then(page().executor { top(it, periodOf(this), getArgument("page", Int::class.java)) })
            )
        )
        .then(literal("list")
            .executor { sender -> withSelf(sender) { list(sender, it, 1) } }
            .then(page().executor { sender -> withSelf(sender) { list(sender, it, getArgument("page", Int::class.java)) } })
        )
        .then(admin())

    private fun admin(): LiteralArgumentBuilder<CommandSourceStack> = literal("admin")
        .requires { it.sender.hasPermission(Permissions.ADMIN) }
        .executor { sendLine(it, msg.help.render(filler, label, true)) }
        .then(literal("online")
            .executor { adminOnline(it, includeAll = false, referrerName = null, page = 1) }
            .then(page().executor { adminOnline(it, includeAll = false, referrerName = null, page = getArgument("page", Int::class.java)) })
            .then(literal("all")
                .executor { adminOnline(it, includeAll = true, referrerName = null, page = 1) }
                .then(page().executor { adminOnline(it, includeAll = true, referrerName = null, page = getArgument("page", Int::class.java)) })
            )
            .then(literal("by")
                .then(referrerArgument()
                    .executor { adminOnline(it, includeAll = true, referrerName = getArgument("referrer", String::class.java), page = 1) }
                    .then(page().executor {
                        adminOnline(it, includeAll = true, referrerName = getArgument("referrer", String::class.java), page = getArgument("page", Int::class.java))
                    })
                )
            )
        )
        .then(literal("pending")
            .executor { pending(it, 1) }
            .then(page().executor { pending(it, getArgument("page", Int::class.java)) })
        )
        .then(literal("stats").executor { stats(it) })
        .then(literal("give")
            .then(playerArgument()
                .executor { bonus(it, getArgument("player", String::class.java), 1) }
                .then(argument("amount", IntegerArgumentType.integer(1))
                    .executor { bonus(it, getArgument("player", String::class.java), getArgument("amount", Int::class.java)) })
            )
        )
        .then(literal("take")
            .then(playerArgument()
                .executor { bonus(it, getArgument("player", String::class.java), -1) }
                .then(argument("amount", IntegerArgumentType.integer(1))
                    .executor { bonus(it, getArgument("player", String::class.java), -getArgument("amount", Int::class.java)) })
            )
        )
        .then(literal("setbonus")
            .then(playerArgument()
                .then(argument("amount", IntegerArgumentType.integer())
                    .executor { sender ->
                        val name = getArgument("player", String::class.java)
                        val amount = getArgument("amount", Int::class.java)
                        async(sender) {
                            val profile = find(sender, name) ?: return@async
                            when (val outcome = service.setBonus(profile.uuid, profile.name, amount, source = "admin")) {
                                is BonusOutcome.Updated -> {
                                    debug("{0} set the bonus of {1} to {2}", sender.name, profile.name, amount)
                                    sender pass msg.admin.bonusSet(filler, profile.name, outcome.standing.bonus, outcome.standing.total)
                                }
                                is BonusOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
                            }
                        }
                    }
                )
            )
        )
        .then(literal("set")
            .then(playerArgument()
                .then(referrerArgument()
                    .executor {
                        setReferrer(it, getArgument("player", String::class.java), getArgument("referrer", String::class.java))
                    }
                )
            )
        )
        .then(literal("redeem")
            .then(playerArgument().executor { redeem(it, getArgument("player", String::class.java)) })
        )
        .then(literal("reset")
            .then(playerArgument().executor { sender ->
                val name = getArgument("player", String::class.java)
                async(sender) {
                    val profile = find(sender, name) ?: return@async
                    val f = filler
                    when (val outcome = service.reset(profile.uuid, profile.name, by = sender.name)) {
                        ResetOutcome.Reset -> sender pass msg.admin.resetDone(f, profile.name)
                        ResetOutcome.NotFound -> sender fail msg.admin.resetNone(f, profile.name)
                        is ResetOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
                    }
                }
            })
        )
        .then(literal("list")
            .then(playerArgument()
                .executor { adminList(it, getArgument("player", String::class.java), 1) }
                .then(page().executor { adminList(it, getArgument("player", String::class.java), getArgument("page", Int::class.java)) })
            )
        )
        .then(log())
        .then(literal("raffle")
            .executor { raffle(it, Period.ALL) }
            .then(periodArgument().executor { sender ->
                val raw = getArgument("period", String::class.java)
                val parsed = Period.parse(raw) ?: return@executor sender fail msg.commands.unknownPeriod(filler, raw)
                raffle(sender, parsed)
            })
        )
        .then(literal("menus")
            .then(literal("reset")
                .executor { resetMenus(it, null) }
                .then(argument("menu", StringArgumentType.word())
                    .suggests { _, builder -> builder.suggestMatching(ShippedMenus.NAMES) }
                    .executor { resetMenus(it, getArgument("menu", String::class.java)) }
                )
            )
        )
        .then(literal("reload").executor { sender ->
            try {
                runtime.reload()
                sender pass msg.commands.reload
            } catch (e: Exception) {
                runtime.log.fail("Failed to reload the configuration", e)
                sender fail msg.commands.reloadFailed(filler, e.message ?: e.javaClass.simpleName)
            }
        })
        .then(literal("debug").executor { it send msg.commands.debug.get(runtime.toggleDebug()) })

    private fun log(): LiteralArgumentBuilder<CommandSourceStack> = literal("log")
        .requires { it.sender.hasPermission(Permissions.LOG) }
        .executor { sendLine(it, msg.help.render(filler, label, true)) }
        .then(literal("player")
            .then(playerArgument()
                .executor { logPlayer(it, getArgument("player", String::class.java), 1) }
                .then(page().executor { logPlayer(it, getArgument("player", String::class.java), getArgument("page", Int::class.java)) })
            )
        )
        .then(literal("alts")
            .then(playerArgument()
                .executor { logAlts(it, getArgument("player", String::class.java), 1) }
                .then(page().executor { logAlts(it, getArgument("player", String::class.java), getArgument("page", Int::class.java)) })
            )
        )
        .then(literal("remove")
            .requires { it.sender.hasPermission(Permissions.REVIEW) }
            .then(playerArgument().executor { review(it, getArgument("player", String::class.java), remove = true) })
        )
        .then(literal("restore")
            .requires { it.sender.hasPermission(Permissions.REVIEW) }
            .then(playerArgument().executor { review(it, getArgument("player", String::class.java), remove = false) })
        )
        .then(literal("ip")
            .then(argument("address", StringArgumentType.greedyString())
                .suggests { ctx, builder ->
                    builder.suggestMatching(visiblePlayers(ctx.source.sender).mapNotNull { service.addressOf(it) }.distinct())
                }
                .executor { sender ->
                    val raw = getArgument("address", String::class.java).trim()
                    val parts = raw.split(Regex("\\s+"))
                    val parsedPage = if (parts.size >= 2) parts.last().toIntOrNull()?.takeIf { p -> p >= 1 } else null
                    val addr = (if (parsedPage != null) parts.dropLast(1).joinToString(" ") else raw).trim('"')
                    logAddress(sender, addr, parsedPage ?: 1)
                }
            )
        )

    // --- Arguments ------------------------------------------------------------------------------------------

    private fun visiblePlayers(viewer: CommandSender): List<Player> =
        runtime.bukkitServer.onlinePlayers.filter { runtime.vanish.canSee(viewer, it) }

    private fun playerArgument(name: String = "player"): RequiredArgumentBuilder<CommandSourceStack, String> =
        argument(name, StringArgumentType.word()).suggests { ctx, builder ->
            builder.suggestMatching(visiblePlayers(ctx.source.sender).map { it.name })
        }

    private fun referrerArgument(): RequiredArgumentBuilder<CommandSourceStack, String> = playerArgument("referrer")

    private fun periodArgument(): RequiredArgumentBuilder<CommandSourceStack, String> =
        argument("period", StringArgumentType.word()).suggests { _, builder ->
            builder.suggestMatching(Period.entries.map { it.key })
        }

    private fun page(): RequiredArgumentBuilder<CommandSourceStack, Int> =
        argument("page", IntegerArgumentType.integer(1))

    private fun openMenu(sender: CommandSender, top: Boolean) = withSelf(sender) { player ->
        val hook = runtime.menu
        val opened = if (hook != null && runtime.config.data.menu.enabled) {
            if (top) hook.openTop(player) else hook.openMain(player)
        } else false
        if (!opened) sender fail msg.commands.menuUnavailable
    }

    private fun self(sender: CommandSender) = withSelf(sender) { player -> info(sender, player.name) }

    private fun withSelf(sender: CommandSender, block: (Player) -> Unit) {
        if (sender is Player) block(sender) else sender fail msg.commands.playerOnly
    }

    private fun address(name: String) = "$name.${runtime.config.data.domain}"

    private suspend fun find(sender: CommandSender, name: String): Profile? =
        PlayerRepository.byName(name) ?: run { sender fail msg.commands.playerNotFound(filler, name); null }

    /** Runs [block] off the region thread, propagating [CancellationException] and reporting other errors to [sender]. */
    private fun async(sender: CommandSender, block: suspend () -> Unit) {
        runtime.scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runtime.log.fail("Failed to run a command of ${sender.name}", e)
                sender fail msg.commands.unexpectedError
            }
        }
    }

    private fun sendLine(sender: CommandSender, text: String) {
        if (text.isNotBlank()) sender send text
    }

    // --- What a player sees ---------------------------------------------------------------------------------

    private fun info(sender: CommandSender, name: String) = async(sender) {
        val profile = find(sender, name) ?: return@async
        val standing = ReferralRepository.standing(profile.uuid, profile.name)
        service.cacheStanding(profile.uuid, standing)
        val pending = ReferralRepository.pendingCount(profile.uuid)
        val position = service.positionOf(profile.uuid)
        val f = filler
        val ownReferral = if (sender is Player && sender.uniqueId == profile.uuid) ReferralRepository.get(profile.uuid) else null
        val referrerName = ownReferral?.takeIf { !it.isSelf }?.let { PlayerRepository.get(it.referrer)?.name ?: "?" }.orEmpty()
        var doneText = ""
        var requiredText = ""
        var percent = 0
        if (ownReferral != null && !ownReferral.isSelf && !ownReferral.isRemoved) {
            requiredText = service.words(runtime.config.data.playtime.requirement().inWholeSeconds)
            if (ownReferral.isRedeemed) {
                percent = 100
                doneText = requiredText
            } else {
                val millis = service.progress(ownReferral)
                percent = ((millis * 100) / service.required.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
                doneText = service.words(millis / 1000)
            }
        }
        val values = Info.Values(
            player = profile.name,
            address = address(profile.name),
            total = standing.total,
            referrals = standing.referrals,
            bonus = standing.bonus,
            position = position,
            pending = pending,
            referrer = referrerName,
            done = doneText,
            required = requiredText,
            percent = percent,
            label = label,
            command = "$label info ${profile.name}",
        )
        sendLine(sender, msg.info.header(f, values))
        sendLine(sender, msg.info.address(f, values))
        sendLine(sender, msg.info.count(f, values))
        if (position != null) sendLine(sender, msg.info.position(f, values))
        if (pending > 0) sendLine(sender, msg.info.pendingCount(f, values))

        if (sender is Player && sender.uniqueId == profile.uuid) when {
            ownReferral == null || ownReferral.isSelf -> sendLine(sender, msg.info.noReferral(f, values))
            ownReferral.isRemoved -> sendLine(sender, msg.info.referralRemoved(f, values))
            ownReferral.isRedeemed -> sendLine(sender, msg.info.referralDone(f, values))
            else -> sendLine(sender, msg.info.progress(f, values))
        }
        sendLine(sender, msg.info.footer(f, values))
    }

    private fun periodOf(context: CommandContext<CommandSourceStack>): Period =
        Period.parse(context.getArgument("period", String::class.java)) ?: Period.ALL

    private fun top(sender: CommandSender, period: Period, page: Int) {
        val board = service.leaderboard(period)
        val pager = Pager(runtime.config.data.leaderboard.perPage, page, *board.toTypedArray())
        val shown = page.coerceIn(1, pager.totalPages)
        val f = filler
        val context = Top.Context(
            page = PageMeta.of(pager, shown),
            period = msg.periods.of(period),
            periodKey = period.key,
            label = label,
            command = "$label top ${period.key}",
        )
        sendLine(sender, msg.top.header(f, context))
        if (board.isEmpty()) sendLine(sender, msg.top.empty(f, context))
        pager.getPage(shown).forEach {
            sendLine(sender, msg.top.entry(f, it.position, it.standing.name, it.standing.total, it.standing.referrals, it.standing.bonus, context))
        }
        if (sender is Player) {
            board.firstOrNull { it.standing.uuid == sender.uniqueId }?.let { mine ->
                sendLine(sender, msg.top.yours(f, mine.position, mine.standing.name, mine.standing.total, mine.standing.referrals, mine.standing.bonus, context))
            }
        }
        sendLine(sender, msg.top.footer(f, context))
    }

    private fun list(sender: CommandSender, player: Player, page: Int) = async(sender) {
        sendList(sender, service.profileOf(player), page, admin = false)
    }

    private suspend fun sendList(sender: CommandSender, profile: Profile, page: Int, admin: Boolean) {
        val perPage = runtime.config.data.leaderboard.perPage
        val count = ReferralRepository.countByReferrer(profile.uuid)
        val meta = PageMeta.of(count, page, perPage)
        val requiredMs = service.required.coerceAtLeast(1L)
        val required = runtime.config.data.playtime.requirement().inWholeSeconds
        val f = filler
        val command = if (admin) "$label admin list ${profile.name}" else "$label list"
        val context = ReferList.Context(profile.name, meta, label, command)
        sendLine(sender, msg.list.header(f, context))
        if (count == 0L) sendLine(sender, msg.list.empty(f, context))
        for (entry in ReferralRepository.byReferrer(profile.uuid, meta.offset, perPage)) {
            val referral = entry.referral
            val status = when {
                referral.isRemoved -> msg.list.removed
                referral.isRedeemed -> msg.list.done
                else -> {
                    val millis = service.progress(referral)
                    val percent = ((millis * 100) / requiredMs).toInt().coerceIn(0, 100)
                    msg.list.progress(f, service.words(millis / 1000), service.words(required), percent)
                }
            }
            sendLine(sender, msg.list.entry(f, entry.referredName, status, context))
        }
        sendLine(sender, msg.list.footer(f, context))
    }

    // --- Admin ----------------------------------------------------------------------------------------------

    private fun adminOnline(sender: CommandSender, includeAll: Boolean, referrerName: String?, page: Int) = async(sender) {
        val filterProfile = if (referrerName != null) find(sender, referrerName) ?: return@async else null
        val entries = service.onlineReferrals(sender, includeAll = includeAll, referrerFilter = filterProfile?.uuid)
        val pager = Pager(runtime.config.data.leaderboard.perPage, page, *entries.toTypedArray())
        val shown = page.coerceIn(1, pager.totalPages)
        val f = filler
        val command = when {
            filterProfile != null -> "$label admin online by ${filterProfile.name}"
            includeAll -> "$label admin online all"
            else -> "$label admin online"
        }
        val context = Online.Context(PageMeta.of(pager, shown), label, command, filterProfile?.name.orEmpty())
        val header = when {
            filterProfile != null -> msg.online.byHeader(f, context)
            includeAll -> msg.online.allHeader(f, context)
            else -> msg.online.header(f, context)
        }
        sendLine(sender, header)
        if (entries.isEmpty()) {
            sendLine(sender, msg.online.empty(f, context))
        } else {
            val requiredSec = runtime.config.data.playtime.requirement().inWholeSeconds
            for (entry in pager.getPage(shown)) sendLine(
                sender,
                when {
                    entry.referral.isRemoved -> msg.online.entryRemoved(f, entry.name, entry.referrerName, context)
                    entry.referral.isRedeemed -> msg.online.entryDone(f, entry.name, entry.referrerName, context)
                    else -> msg.online.entryOpen(
                        f,
                        entry.name,
                        entry.referrerName,
                        service.words(entry.progressMillis / 1000),
                        service.words(requiredSec),
                        entry.progressPercent,
                        context,
                    )
                },
            )
        }
        sendLine(sender, msg.online.footer(f, context))
    }

    private fun pending(sender: CommandSender, page: Int) = async(sender) {
        val perPage = runtime.config.data.leaderboard.perPage
        val total = ReferralRepository.countPending()
        val meta = PageMeta.of(total, page, perPage)
        val f = filler
        val context = Pending.Context(meta, label, "$label admin pending")
        sendLine(sender, msg.pending.header(f, context))
        if (total == 0L) {
            sendLine(sender, msg.pending.empty(f, context))
        } else {
            val requiredMs = service.required.coerceAtLeast(1L)
            val requiredSec = runtime.config.data.playtime.requirement().inWholeSeconds
            for (entry in ReferralRepository.pending(meta.offset, perPage)) {
                val millis = service.progress(entry.referral)
                val percent = ((millis * 100) / requiredMs).toInt().coerceIn(0, 100)
                sendLine(
                    sender,
                    msg.pending.entry(
                        f,
                        entry.referredName,
                        entry.referrerName,
                        service.words(millis / 1000),
                        service.words(requiredSec),
                        percent,
                        context,
                    ),
                )
            }
        }
        sendLine(sender, msg.pending.footer(f, context))
    }

    private fun stats(sender: CommandSender) = async(sender) {
        val summary = ReferralRepository.stats()
        val allOnline = service.onlineReferrals(sender, includeAll = true)
        val f = filler
        val values = Stats.Values(
            players = summary.players,
            total = summary.totalReferrals,
            completed = summary.completed,
            pending = summary.pending,
            removed = summary.removed,
            activeOnline = allOnline.count { it.referral.isOpen },
            totalOnline = allOnline.size,
            bonus = summary.totalBonus,
            label = label,
            command = "$label admin stats",
        )
        sendLine(sender, msg.stats.header(f, values))
        sendLine(sender, msg.stats.players(f, values))
        sendLine(sender, msg.stats.referrals(f, values))
        sendLine(sender, msg.stats.online(f, values))
        sendLine(sender, msg.stats.bonus(f, values))
        sendLine(sender, msg.stats.footer(f, values))
    }

    private fun adminList(sender: CommandSender, name: String, page: Int) = async(sender) {
        val profile = find(sender, name) ?: return@async
        sendList(sender, profile, page, admin = true)
    }

    private fun bonus(sender: CommandSender, name: String, amount: Int) = async(sender) {
        val profile = find(sender, name) ?: return@async
        when (val outcome = service.addBonus(profile.uuid, profile.name, amount, source = "admin")) {
            is BonusOutcome.Updated -> {
                debug("{0} changed the bonus of {1} by {2}", sender.name, profile.name, amount)
                val f = filler
                sender pass if (amount > 0) {
                    msg.admin.given(f, profile.name, amount, outcome.standing.bonus, outcome.standing.total)
                } else {
                    msg.admin.taken(f, profile.name, -amount, outcome.standing.bonus, outcome.standing.total)
                }
            }
            is BonusOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
        }
    }

    private fun setReferrer(sender: CommandSender, playerName: String, referrerName: String) = async(sender) {
        val target = find(sender, playerName) ?: return@async
        val referrer = find(sender, referrerName) ?: return@async
        val f = filler
        when (val outcome = service.adminSetReferrer(target, referrer, by = sender.name)) {
            SetOutcome.Created -> sender pass msg.admin.setCreated(f, target.name, referrer.name)
            is SetOutcome.Switched -> sender pass msg.admin.setSwitched(f, target.name, referrer.name)
            SetOutcome.Same -> sender fail msg.admin.setSame(f, target.name, referrer.name)
            SetOutcome.Self -> sender fail msg.admin.setSelf
            SetOutcome.AlreadyRedeemed -> sender fail msg.admin.alreadyRedeemed(f, target.name)
            SetOutcome.Removed -> sender fail msg.admin.referralRemoved(f, target.name)
            is SetOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
        }
    }

    private fun redeem(sender: CommandSender, name: String) = async(sender) {
        val profile = find(sender, name) ?: return@async
        val referral = ReferralRepository.get(profile.uuid)
        val f = filler
        when {
            referral == null || referral.isSelf -> sender fail msg.admin.notReferred(f, profile.name)
            referral.isRemoved -> sender fail msg.admin.referralRemoved(f, profile.name)
            referral.isRedeemed -> sender fail msg.admin.alreadyRedeemed(f, profile.name)
            else -> when (val outcome = service.completeWithOutcome(profile.uuid, source = "admin")) {
                CompleteOutcome.Completed -> sender pass msg.admin.redeemed(f, profile.name)
                CompleteOutcome.NotApplicable -> sender fail msg.admin.alreadyRedeemed(f, profile.name)
                is CompleteOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
            }
        }
    }

    internal fun resetMenus(sender: CommandSender, menuName: String?) {
        if (!sender.hasPermission(Permissions.ADMIN)) return sender fail msg.commands.noPermission
        val hook = runtime.menu?.takeIf { runtime.config.data.menu.enabled }
            ?: return sender fail msg.admin.menusUnavailable
        val f = filler
        val normalized = menuName?.trim()?.lowercase()?.let(ShippedMenus::current)
        if (normalized != null && normalized !in ShippedMenus.NAMES) {
            return sender fail msg.admin.menusUnknown(f, menuName.orEmpty(), ShippedMenus.NAMES.joinToString())
        }
        async(sender) {
            val written = withContext(Dispatchers.IO) { hook.resetMenus(normalized) }
            runtime.runGlobal {
                hook.registerMenus()
                runtime.runOwned(sender) {
                    if (written.isEmpty()) sender pass msg.admin.menusUpToDate
                    else sender pass msg.admin.menusReset(f, written.joinToString())
                }
            }
        }
    }

    // --- The address log -------------------------------------------------------------------------------------

    private fun logPlayer(sender: CommandSender, name: String, page: Int) = async(sender) {
        val profile = find(sender, name) ?: return@async
        val perPage = runtime.config.data.leaderboard.perPage
        val meta = PageMeta.of(IpRepository.countByPlayer(profile.uuid), page, perPage)
        val sightings = IpRepository.byPlayer(profile.uuid, meta.offset, perPage)
        val f = filler
        val context = Log.Context(meta, label, "$label admin log player ${profile.name}", player = profile.name)
        sendLine(sender, msg.log.playerHeader(f, context))
        sendLine(sender, msg.log.referral(f, status(ReferralRepository.get(profile.uuid)), context))
        if (sightings.isEmpty()) sendLine(sender, msg.log.empty(f, context))
        sightings.forEach { sendLine(sender, msg.log.playerEntry(f, it.address, time(it.firstSeen), time(it.lastSeen), context)) }
        if (!runtime.config.data.log.enabled) sendLine(sender, msg.log.disabled)
        sendLine(sender, msg.log.footer(f, context))
    }

    private fun logAddress(sender: CommandSender, text: String, page: Int) = async(sender) {
        val f = filler
        val address = IpRepository.normalize(text) ?: return@async sender fail msg.log.badAddress(f, text)
        val perPage = runtime.config.data.leaderboard.perPage
        val meta = PageMeta.of(IpRepository.countByAddress(address), page, perPage)
        val accounts = IpRepository.byAddress(address, meta.offset, perPage)
        val context = Log.Context(meta, label, "$label admin log ip $address", address = address)
        sendLine(sender, msg.log.ipHeader(f, context))
        if (accounts.isEmpty()) sendLine(sender, msg.log.empty(f, context))
        accounts.forEach { sendLine(sender, msg.log.accountEntry(f, it.name, time(it.lastSeen), status(it.referral), context)) }
        sendLine(sender, msg.log.footer(f, context))
    }

    private fun logAlts(sender: CommandSender, name: String, page: Int) = async(sender) {
        val profile = find(sender, name) ?: return@async
        val alts = IpRepository.alts(profile.uuid)
        val pager = Pager(runtime.config.data.leaderboard.perPage, page, *alts.toTypedArray())
        val shown = page.coerceIn(1, pager.totalPages)
        val f = filler
        val context = Log.Context(PageMeta.of(pager, shown), label, "$label admin log alts ${profile.name}", player = profile.name)
        sendLine(sender, msg.log.altsHeader(f, context))
        if (alts.isEmpty()) sendLine(sender, msg.log.empty(f, context))
        pager.getPage(shown).forEach {
            sendLine(sender, msg.log.altEntry(f, it.name, time(it.lastSeen), status(it.referral), it.addresses.joinToString(), context))
        }
        sendLine(sender, msg.log.footer(f, context))
    }

    private fun review(sender: CommandSender, name: String, remove: Boolean) = async(sender) {
        val profile = find(sender, name) ?: return@async
        val referral = ReferralRepository.get(profile.uuid)
        val f = filler
        when {
            referral == null -> sender fail msg.admin.notReferred(f, profile.name)
            remove && referral.isRemoved -> sender fail msg.log.alreadyRemoved(f, profile.name)
            !remove && !referral.isRemoved -> sender fail msg.log.notRemoved(f, profile.name)
            remove -> when (val outcome = service.removeWithOutcome(profile.uuid, sender.name)) {
                ReviewOutcome.Applied -> sender pass msg.log.removed(f, profile.name)
                ReviewOutcome.NotApplicable -> sender fail msg.log.alreadyRemoved(f, profile.name)
                is ReviewOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
            }
            else -> when (val outcome = service.restoreWithOutcome(profile.uuid)) {
                ReviewOutcome.Applied -> sender pass msg.log.restored(f, profile.name)
                ReviewOutcome.NotApplicable -> sender fail msg.log.notRemoved(f, profile.name)
                is ReviewOutcome.Canceled -> outcome.reason.takeIf { it.isNotBlank() }?.let { sender fail it }
            }
        }
    }

    private fun status(referral: Referral?): String {
        val f = filler
        val progress = when {
            referral == null -> msg.log.statusNone
            referral.redeemed != null -> msg.log.statusDone(f, time(referral.redeemed), service.words(referral.playtimeMillis / 1000))
            else -> msg.log.statusOpen(
                f,
                service.words(service.progress(referral) / 1000),
                service.words(runtime.config.data.playtime.requirement().inWholeSeconds),
            )
        }
        return progress + if (referral?.removed != null) msg.log.statusRemoved(f, referral.removedBy ?: "?", time(referral.removed)) else ""
    }

    private fun time(millis: Long): String = TIME.format(Instant.ofEpochMilli(millis))

    private fun raffle(sender: CommandSender, period: Period) = async(sender) {
        val f = filler
        when (val outcome = service.drawRaffle(period)) {
            RaffleOutcome.RefreshFailed -> sender fail msg.commands.unexpectedError
            RaffleOutcome.NoEligible -> sender fail msg.admin.noWinner
            is RaffleOutcome.Winner -> sender pass if (period == Period.ALL) {
                msg.admin.raffle(f, outcome.profile.name)
            } else {
                msg.admin.rafflePeriod(f, msg.periods.of(period), outcome.profile.name)
            }
        }
    }
}
