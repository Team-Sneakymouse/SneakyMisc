package com.danidipp.sneakymisc.leaderboards

import com.danidipp.sneakymisc.SneakyMisc
import com.danidipp.sneakymisc.SneakyMiscCommand
import com.danidipp.sneakymisc.SneakyModule
import com.danidipp.sneakymisc.leaderboards.commands.LeaderboardDebugCommand
import com.sneakyvariables.api.Scope
import com.sneakyvariables.api.SneakyVariables
import com.sneakyutils.util.ServerUtil
import net.sneakycharactermanager.paper.handlers.character.Character
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.server.ServerLoadEvent
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

import com.danidipp.sneakypocketbase.AsyncPocketbaseEvent
import com.danidipp.sneakypocketbase.PocketbaseProvider

class LeaderboardsModule(val plugin: SneakyMisc): SneakyModule() {
    companion object { val deps = listOf("SneakyPocketbase", "SneakyVariables") }
    // Also read from the async Pocketbase event
    val leaderboards = ConcurrentHashMap<String, Leaderboard>()
    val HALF_MINUTE = 20L * 30L
    
    private val db = LeaderboardDB(plugin.logger)
    private val pending = PendingLeaderboards(
        LeaderboardConfig.load(File(plugin.dataFolder, "leaderboards.yml"), plugin.logger)
    ) { SneakyVariables.api().definition(it) }

    // MagicSpells defines its variables after startup, and says so with MagicSpellsLoadedEvent
    private val awaitsMagicSpells = Bukkit.getPluginManager().isPluginEnabled("MagicSpells")

    override val commands: List<SneakyMiscCommand> = listOf(
        SneakyMiscCommand(LeaderboardDebugCommand(plugin, this).build().build(), "Debug command for leaderboard cache")
    )
    override val listeners: List<Listener> = listOfNotNull(object: Listener {
        @EventHandler
        fun onServerLoad(event: ServerLoadEvent) {
            startReadyLeaderboards()
            if (!awaitsMagicSpells) warnAboutMissingVariables()
        }

        @EventHandler
        fun onPocketbaseEvent(event: AsyncPocketbaseEvent) {
            val record = db.parseEvent(event) ?: return
            val leaderboard = leaderboards[record.leaderboard] ?: run {
                plugin.logger.fine("Received Pocketbase update for unconfigured leaderboard '${record.leaderboard}'")
                return
            }

            plugin.logger.fine("Received Pocketbase update for ${record.leaderboard} (name: ${record.name}, value: ${record.value})")
            val applied = leaderboard.handleRealtimeUpdate(record, event.action)
            if (!applied) return
            
            // Immediately update displays for this leaderboard
            Bukkit.getScheduler().runTask(plugin, Runnable {
                leaderboard.updateDisplays()
            })
        }
    }, if (awaitsMagicSpells) MagicSpellsLoadedListener {
        startReadyLeaderboards()
        warnAboutMissingVariables()
    } else null)

    init {
        val pb = PocketbaseProvider.getApi()
        pb.whenReady {
            plugin.logger.info("Subscribing to Pocketbase leaderboard updates ('${db.LEADERBOARDS_COLLECTION}')")
            pb.subscribe(db.LEADERBOARDS_COLLECTION)
        }

        startReadyLeaderboards()

        if (isDevServer(ServerUtil.getServerId())) {
            plugin.logger.info("Development server: leaderboards are shown, but scores are not sent")
        } else {
            startSendingScores()
        }
    }

    private fun startSendingScores() {
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            if (leaderboards.isEmpty()) return@Runnable
            
            for (player in Bukkit.getOnlinePlayers()) {
                val character = Character.get(player) ?: continue

                // Get player's specific date variable (yyMMdd)
                val dateInt = number(player, "leaderboardCount").toInt()
                
                // Convert yyMMdd to ISO format with time 00:00:00 in UTC-7, or use current server date if invalid
                val playerDateStr = if (dateInt > 0) {
                   try {
                       val year = 2000 + (dateInt / 10000)
                       val month = (dateInt % 10000) / 100
                       val day = dateInt % 100
                       val localDate = LocalDate.of(year, month, day)
                       // 00:00:00 in UTC-7
                       localDate.atStartOfDay(ZoneId.of("UTC-07:00")).toInstant().toString()
                   } catch (e: Exception) {
                       // Current server date at 00:00:00 UTC-7
                       LocalDate.now(ZoneId.of("UTC-07:00")).atStartOfDay(ZoneId.of("UTC-07:00")).toInstant().toString()
                   }
                } else {
                    // Current server date at 00:00:00 UTC-7
                    LocalDate.now(ZoneId.of("UTC-07:00")).atStartOfDay(ZoneId.of("UTC-07:00")).toInstant().toString()
                }

                for ((_, leaderboard) in leaderboards) {
                    val value = number(player, leaderboard.valueVariable)
                    leaderboard.updateScore(
                        LeaderboardScoreSample(
                            accountId = player.uniqueId,
                            characterId = UUID.fromString(character.characterUUID),
                            characterName = character.nameUnformatted,
                            value = value,
                            leaderboardDate = playerDateStr,
                        )
                    )
                }
            }
        }, HALF_MINUTE, HALF_MINUTE)
    }

    /** Starts every leaderboard whose variables exist by now. Called again whenever more may have been defined. */
    private fun startReadyLeaderboards() {
        for (config in pending.takeReady()) {
            val leaderboard = Leaderboard(
                plugin = plugin,
                db = db,
                name = config.name,
                type = config.type,
                valueVariable = config.valueVariable,
                displayVariables = config.displayVariables
            )
            leaderboards[config.name] = leaderboard
            plugin.logger.info("Leaderboard '${config.name}' initialized with ${config.displayVariables.size} display variables, loading initial data")
            leaderboard.loadInitialData {
                plugin.logger.info("Updating displays for leaderboard '${config.name}' after initial data load")
                leaderboard.updateDisplays()
            }
        }
    }

    private fun warnAboutMissingVariables() = pending.problems().forEach(plugin.logger::warning)

    private fun number(player: Player, name: String): Double {
        val vars = SneakyVariables.api()
        val def = vars.definition(name) ?: return 0.0
        val owner = when (def.scope()) {
            Scope.PLAYER -> vars.player(player)
            Scope.CHARACTER -> vars.character(player) ?: return 0.0
            Scope.GLOBAL -> vars.global()
        }
        return owner.getNumber(name)
    }
}

/**
 * Scores are stored per account and day, and a score of 0 deletes the record. A development server that shares
 * the database would overwrite or delete the scores players earned on the live server.
 */
internal fun isDevServer(serverId: String?): Boolean = serverId != null && serverId.split('-').any { it == "dev" }
