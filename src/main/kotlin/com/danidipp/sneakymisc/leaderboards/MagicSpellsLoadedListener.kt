package com.danidipp.sneakymisc.leaderboards

import com.nisovin.magicspells.events.MagicSpellsLoadedEvent
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener

/** Only create this while MagicSpells is enabled: without it, the event class doesn't exist. */
internal class MagicSpellsLoadedListener(private val onLoaded: () -> Unit) : Listener {
    @EventHandler
    fun onMagicSpellsLoaded(event: MagicSpellsLoadedEvent) = onLoaded()
}
