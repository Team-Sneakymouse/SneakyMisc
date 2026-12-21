package com.danidipp.sneakymisc.crates

import com.danidipp.sneakymisc.SneakyMisc
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.Tag
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.EventExecutor

object CrateGui {
    val storageSlots = setOf(3, 4, 5, 12, 13, 14, 21, 22, 23)
    private val decorationKey = NamespacedKey("sneakymisc", "crate_decoration")
    private val invisibleItemModel = NamespacedKey("lom", "invisible")
    val fillerItem: ItemStack by lazy {
        markDecoration(CrateUtils.makeItem(Material.RABBIT_FOOT, invisibleItemModel))
    }

    /**
     * CMI backpack opens stay reflective on purpose: full CMI has no public Maven artifact
     * (team vendoring lives under MagicSpells `libs/`), so there is nothing to `compileOnly`.
     * Runtime still joins CMI's classpath when present (paper-plugin.yml).
     */
    fun registerExternalEvents(plugin: SneakyMisc) {
        val eventClass = runCatching {
            Class.forName("com.Zrips.CMI.events.CMIBackpackOpenEvent").asSubclass(Event::class.java)
        }.getOrNull() ?: return

        Bukkit.getPluginManager().registerEvent(
            eventClass,
            listener,
            EventPriority.NORMAL,
            EventExecutor { _, event -> handleBackpackOpenEvent(eventClass, event) },
            plugin,
            false,
        )
    }

    private fun handleBackpackOpenEvent(eventClass: Class<out Event>, event: Event) {
        if (!eventClass.isInstance(event)) return

        runCatching {
            event.javaClass.getMethod("setCancelled", Boolean::class.javaPrimitiveType).invoke(event, true)
            val backpack = event.javaClass.getMethod("getShulkerbackpack").invoke(event) ?: return@runCatching
            val player = event.javaClass.getMethod("getPlayer").invoke(event) as? Player ?: return@runCatching
            val original = player.inventory.itemInMainHand
            val prepared = CrateMigration.prepare(original)
            if (prepared.resolution.definitionOrNull(player) == null) return@runCatching
            if (prepared.item !== original) {
                if (Crate.get(backpack)?.inventory?.viewers?.isNotEmpty() == true) {
                    CrateResolution.Failure("Close the crate before migrating it.").definitionOrNull(player)
                    return@runCatching
                }
                val source = backpack.javaClass.getMethod("getShulkerBox").invoke(backpack) as? ItemStack
                if (source != original) {
                    CrateResolution.Failure("The backpack source does not match the held item.").definitionOrNull(player)
                    return@runCatching
                }
                backpack.javaClass.getMethod("setShulkerBox", ItemStack::class.java).invoke(backpack, prepared.item)
                player.inventory.setItemInMainHand(prepared.item)
                Crate.forget(backpack)
            }
            val crate = Crate.get(backpack) ?: Crate(backpack)
            // Another plugin may have cancelled an earlier opening, which leaves no close event to unlock the slot.
            if (crate.inventory.viewers.isEmpty()) crate.unlockHeldSlot()
            if (crate.isValid(player)) player.openInventory(crate.inventory)
        }.onFailure {
            SneakyMisc.getInstance().logger.warning("Could not open CMI backpack as a crate: ${it.message}")
        }
    }

    val listener: Listener = object : Listener {
        @EventHandler(ignoreCancelled = true)
        fun onInventoryDrag(event: InventoryDragEvent) {
            val crate = event.inventory.holder as? Crate ?: return
            val definition = crate.definition
            if (!crate.isValid(event.whoClicked as? Player) || definition == null) {
                event.isCancelled = true
                Bukkit.getScheduler().runTask(SneakyMisc.getInstance(), Runnable { event.view.close() })
                return
            }

            for ((rawSlot, item) in event.newItems) {
                if (rawSlot >= event.view.topInventory.size) {
                    if (!crate.locksSlot(event.view.convertSlot(rawSlot))) continue
                    event.isCancelled = true
                    return
                }
                if (rawSlot !in storageSlots || !definition.accepts(item)) {
                    event.isCancelled = true
                    return
                }
            }
        }

        @EventHandler(ignoreCancelled = true)
        fun onInventoryClick(event: InventoryClickEvent) {
            val crate = event.inventory.holder as? Crate ?: return
            if (!crate.isValid(event.whoClicked as? Player)) {
                event.isCancelled = true
                Bukkit.getScheduler().runTask(SneakyMisc.getInstance(), Runnable { event.view.close() })
                return
            }

            if (touchesOpenCrate(crate, event)) {
                event.isCancelled = true
                return
            }

            val inCrate = event.clickedInventory == event.view.topInventory
            if (inCrate && (event.slot !in storageSlots || isDecoration(event.currentItem))) {
                event.isCancelled = true
                return
            }

            val incoming = when (event.action) {
                InventoryAction.MOVE_TO_OTHER_INVENTORY -> if (!inCrate) event.currentItem else null
                InventoryAction.PLACE_ALL, InventoryAction.PLACE_ONE, InventoryAction.PLACE_SOME,
                InventoryAction.SWAP_WITH_CURSOR -> if (inCrate) event.cursor else null
                InventoryAction.HOTBAR_SWAP, InventoryAction.HOTBAR_MOVE_AND_READD -> if (inCrate) {
                    if (event.click == ClickType.SWAP_OFFHAND) event.whoClicked.inventory.itemInOffHand
                    else event.hotbarButton.takeIf { it >= 0 }?.let(event.whoClicked.inventory::getItem)
                } else null
                InventoryAction.UNKNOWN -> {
                    event.isCancelled = true
                    return
                }
                else -> null
            }
            if (incoming != null && incoming.type != Material.AIR && crate.definition?.accepts(incoming) != true) {
                event.isCancelled = true
            }
        }

        @EventHandler(ignoreCancelled = true)
        fun onSwapHands(event: PlayerSwapHandItemsEvent) {
            if (holdsOpenCrate(event.player)) event.isCancelled = true
        }

        @EventHandler(ignoreCancelled = true)
        fun onDrop(event: PlayerDropItemEvent) {
            if (!Tag.SHULKER_BOXES.isTagged(event.itemDrop.itemStack.type) || !holdsOpenCrate(event.player)) return
            // The item has already left the slot here. Other shulker boxes can still be dropped.
            if (openCrate(event.player)?.isValid() == false) event.isCancelled = true
        }

        @EventHandler(ignoreCancelled = true)
        fun onInventoryOpen(event: InventoryOpenEvent) {
            if (event.inventory.holder is org.bukkit.block.ShulkerBox) {
                event.isCancelled = true
                return
            }
            val player = event.player as? Player ?: return
            val crate = event.inventory.holder as? Crate ?: return
            if (!crate.isValid(player)) {
                event.isCancelled = true
                Bukkit.getScheduler().runTask(SneakyMisc.getInstance(), Runnable { event.view.close() })
                return
            }

            crate.lockHeldSlot(player)
            crate.definition?.let { event.inventory.maxStackSize = it.maxStackSize }
            player.playSound(crate.location, Sound.BLOCK_CHEST_OPEN, SoundCategory.BLOCKS, 1.0f, 1.0f)
            if (player.hasPermission(DEBUG_PERMISSION)) {
                player.sendMessage(Component.text(
                    "Crate ${crate.inventory.hashCode()}: ${crate.definition?.contentItemId}",
                    NamedTextColor.GRAY,
                ))
            }
        }

        /** The drops are collected before the window closes, so the crate among them needs its current contents. */
        @EventHandler(priority = EventPriority.LOWEST)
        fun onDeath(event: PlayerDeathEvent) {
            val crate = openCrate(event.player) ?: return
            val before = crate.heldItem(event.player)?.clone() ?: return
            crate.save()
            val saved = crate.heldItem(event.player) ?: return
            val drop = event.drops.indexOfFirst { it == before }
            if (drop >= 0) event.drops[drop] = saved.clone()
        }

        @EventHandler
        fun onInventoryClose(event: InventoryCloseEvent) {
            val player = event.player as? Player ?: return
            val crate = event.inventory.holder as? Crate ?: return
            // A reload can remove the definition while the GUI is open. Still persist its contents.
            crate.save()
            if (crate.isValid(player)) {
                player.playSound(crate.location, Sound.BLOCK_CHEST_CLOSE, SoundCategory.BLOCKS, 1.0f, 1.0f)
            } else {
                player.sendActionBar(Component.text("Inconsistent crate state", NamedTextColor.RED))
            }
            crate.unlockHeldSlot()
        }
    }

    fun isDecoration(item: ItemStack?): Boolean =
        item?.itemMeta?.persistentDataContainer?.has(decorationKey, PersistentDataType.BYTE) == true

    private fun openCrate(player: Player): Crate? = player.openInventory.topInventory.holder as? Crate

    /** Whether the item in the player's main hand is a crate whose window is open. */
    fun holdsOpenCrate(player: Player): Boolean =
        openCrate(player)?.locksSlot(player.inventory.heldItemSlot) == true

    /** The crate item stays in its slot while it is open: its contents are only written back to it on close. */
    private fun touchesOpenCrate(crate: Crate, event: InventoryClickEvent): Boolean {
        if (event.hotbarButton >= 0 && crate.locksSlot(event.hotbarButton)) return true
        if (event.clickedInventory == event.view.bottomInventory && crate.locksSlot(event.slot)) return true
        if (event.action != InventoryAction.COLLECT_TO_CURSOR) return false
        return (0..8).any { crate.locksSlot(it) && event.whoClicked.inventory.getItem(it)?.isSimilar(event.cursor) == true }
    }

    private fun markDecoration(item: ItemStack): ItemStack {
        val meta = item.itemMeta
        meta.persistentDataContainer.set(decorationKey, PersistentDataType.BYTE, 1.toByte())
        item.itemMeta = meta
        return item
    }

    fun getFiller(slot: Int, definition: CrateDefinition?): ItemStack? = when (slot) {
        in storageSlots -> null
        0 -> definition?.let {
            val item = ItemStack(Material.JIGSAW)
            val meta = item.itemMeta
            meta.itemModel = it.itemModel
            val modelData = meta.customModelDataComponent
            modelData.strings = listOf("background")
            meta.setCustomModelDataComponent(modelData)
            meta.setHideTooltip(true)
            item.itemMeta = meta
            markDecoration(item)
        } ?: fillerItem
        else -> fillerItem
    }

    private const val DEBUG_PERMISSION = "dipp.debug"
}
