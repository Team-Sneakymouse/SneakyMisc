package com.danidipp.sneakymisc

import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.plugin.bootstrap.BootstrapContext
import org.bukkit.Bukkit
import org.bukkit.command.Command
import org.bukkit.event.Listener

/**
 * A self-contained mechanic whose commands and listeners are registered by [SneakyMisc].
 * Mechanics that require another plugin expose a `deps` list checked before construction in
 * `SneakyMisc.onEnable`. Declare those plugins in `src/resources/paper-plugin.yml` too, with
 * optional dependencies marked `required: false` and `join-classpath: true`. That check only works for base and
 * third-party plugins, which load first (`load: BEFORE`). Our other plugins are `load: OMIT` and may enable later:
 * check them at each use, or set things up with SneakyUtils' `Plugins.whenEnabled`.
 * Optional integrations in always-registered mechanics must remain loadable when the plugin is absent.
 */
abstract class SneakyModule {
    open val commands: List<SneakyMiscCommand> = listOf()
    open val listeners: List<Listener> = listOf()

    /** Called when the plugin is disabled. Its listeners no longer hear anything by then. */
    open fun stop() {}

    open fun registerBrigadierCommands(commands: Commands) {}
}
