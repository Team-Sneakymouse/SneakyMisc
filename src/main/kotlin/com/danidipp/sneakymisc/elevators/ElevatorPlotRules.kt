package com.danidipp.sneakymisc.elevators

import com.sneakyplots.api.SneakyPlotsApi
import org.bukkit.NamespacedKey
import org.bukkit.block.Block
import org.bukkit.plugin.Plugin

/**
 * Tells SneakyPlots which buttons are elevator controls, so its build rules check them as [ElevatorsModule.THING]
 * instead of as a button. Linked frames need no call: they carry [ElevatorsModule.PLOTS_THING].
 *
 * Only this file names SneakyPlots classes. It must not be touched unless that plugin is enabled.
 */
internal object ElevatorPlotRules {
    /** Throws a [LinkageError] when SneakyPlots predates `nameBlocks`. SneakyPlots forgets [thingOf] when [plugin] disables. */
    fun register(plugin: Plugin, thingOf: (Block) -> NamespacedKey?) {
        plugin.server.servicesManager.load(SneakyPlotsApi::class.java)?.nameBlocks(plugin) { thingOf(it) }
    }
}
