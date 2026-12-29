package com.danidipp.sneakymisc

import com.danidipp.sneakymisc.closeinventory.CloseInventoryModule
import com.danidipp.sneakymisc.attributes.AttributesModule
import com.danidipp.sneakymisc.crates.CratesModule
import com.danidipp.sneakymisc.elevators.ElevatorsModule
import com.danidipp.sneakymisc.forceloadregion.ForceLoadRegionModule
import com.danidipp.sneakymisc.worldpaste.WorldPasteModule
import com.danidipp.sneakymisc.lomarchive.LomArchiveModule
import com.danidipp.sneakymisc.magicspells.MagicSpellsModule
import com.danidipp.sneakymisc.nophysics.NoPhysicsModule
import com.danidipp.sneakymisc.paintings.PaintingsModule
import com.danidipp.sneakymisc.phonebook.PhonebookModule
import com.danidipp.sneakymisc.pluginversionhistory.PluginVersionHistoryModule
import com.danidipp.sneakymisc.clientupdatereminder.ClientUpdateReminderModule
import com.danidipp.sneakymisc.ptimereset.PTimeResetModule
import com.danidipp.sneakymisc.deathsound.DeathSoundModule
import com.sneakyutils.util.Plugins
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.bukkit.Bukkit
import org.bukkit.plugin.java.JavaPlugin

class SneakyMisc : JavaPlugin() {
    private val modules = mutableListOf<SneakyModule>()

    override fun onLoad() {
        instance = this
    }
    override fun onEnable() {
        registerModule(AttributesModule(logger))
        registerModule(CratesModule(this))
        if (dependenciesAvailable(ClientUpdateReminderModule.deps)) registerModule(ClientUpdateReminderModule())
        if (dependenciesAvailable(PTimeResetModule.deps))       registerModule(PTimeResetModule())
        if (dependenciesAvailable(ElevatorsModule.deps)) {
            val elevators = ElevatorsModule(logger)
            registerModule(elevators)
            Plugins.whenEnabled(this, "SneakyPlots") { elevators.nameCallButtons() }
        }
        if (dependenciesAvailable(CloseInventoryModule.deps))   registerModule(CloseInventoryModule())
        if (dependenciesAvailable(MagicSpellsModule.deps))       registerModule(MagicSpellsModule(this))
        if (dependenciesAvailable(ForceLoadRegionModule.deps))  registerModule(ForceLoadRegionModule())
        if (dependenciesAvailable(WorldPasteModule.deps))       registerModule(WorldPasteModule(this))
        registerModule(PaintingsModule())
        registerModule(DeathSoundModule())
        // SneakyDB is optional; without it the mechanic logs one line at startup and records nothing.
        registerModule(PluginVersionHistoryModule(this))
        if (dependenciesAvailable(LomArchiveModule.deps))
            if (Bukkit.getWorld("lom_archive") != null)  registerModule(LomArchiveModule(logger, "lom_archive"))
        if (dependenciesAvailable(PhonebookModule.deps)) {
            // The Phonebook only exists with SneakyCellPhones, which may enable after this plugin. Its command can only be
            // registered from here; Paper asks for the commands once every plugin is enabled.
            var phonebook: PhonebookModule? = null
            registerCommands { phonebook }
            Plugins.whenEnabled(this, "SneakyCellPhones") { phonebook = PhonebookModule(this).also { startModule(it) } }
        }
//        if (dependenciesAvailable(NoPhysicsModule.deps))        registerModule(NoPhysicsModule())
    }
    override fun onDisable() {
        for (module in modules) runCatching { module.stop() }.onFailure { logger.severe("Stopping ${module.javaClass.name} failed: $it") }
        modules.clear()
    }

    private fun dependenciesAvailable(dependencies: List<String>) = dependencies.all { Bukkit.getPluginManager().isPluginEnabled(it) }
    private fun registerModule(module: SneakyModule) {
        startModule(module)
        registerCommands { module }
    }

    /** Only from [onEnable]: Paper refuses command handlers after it. [find] is asked when Paper collects the commands. */
    private fun registerCommands(find: () -> SneakyModule?) {
        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            val module = find() ?: return@registerEventHandler
            module.registerBrigadierCommands(event.registrar())
            for (command in module.commands) event.registrar().register(command.node, command.description)
        }
    }

    private fun startModule(module: SneakyModule) {
        modules.add(module)
        logger.info("Registering module ${module.javaClass.name} with ${module.commands.size} commands and ${module.listeners.size} listeners")

        for (listener in module.listeners) {
            Bukkit.getServer().pluginManager.registerEvents(listener, this)
        }
    }

    companion object {
        const val IDENTIFIER = "sneakymisc"
        const val AUTHORS = "Team Sneakymouse"
        const val VERSION = "1.0"
        private lateinit var instance: SneakyMisc

        fun getInstance(): SneakyMisc {
            return instance
        }
    }
}
