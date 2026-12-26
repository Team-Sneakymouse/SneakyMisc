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

            val topSize = event.view.topInventory.size
            val lockedSlot = crate.heldSlot
            if (lockedSlot != null &&
                HeldCrateLock.blocksDrag(lockedSlot, event.rawSlots.filter { it >= topSize }.map(event.view::convertSlot))
            ) {
                event.isCancelled = true
                return
            }

            for ((rawSlot, item) in event.newItems) {
                if (rawSlot >= topSize) continue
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

            val lockedSlot = crate.heldSlot
            if (lockedSlot != null && HeldCrateLock.blocksClick(
                    lockedSlot,
                    playerSlot = event.slot.takeIf { event.clickedInventory == event.view.bottomInventory },
                    hotbarButton = event.hotbarButton,
                    action = event.action,
                    lockedSlotMatchesCursor = event.whoClicked.inventory.getItem(lockedSlot)?.isSimilar(event.cursor) == true,
                )
            ) {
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

        /**
         * Paper collects the drops before the event and closes the window only after it, when the drops are already
         * spawned. Closing here first saves the crate through the normal close path while its slot still holds it;
         * the drop collected from that slot is then swapped for the saved item.
         */
        @EventHandler(priority = EventPriority.LOWEST)
        fun onDeath(event: PlayerDeathEvent) {
            val player = event.player
            val slot = openCrate(player)?.heldSlot ?: return
            val before = player.inventory.getItem(slot)?.clone() ?: return
            player.closeInventory()
            val saved = player.inventory.getItem(slot) ?: return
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

    /**
     * Saves and closes every open crate. A plugin that is being disabled gets no InventoryCloseEvent, so on a server
     * stop [listener] never saves what was put in or taken out of a crate that is still open.
     */
    fun closeAll(online: Collection<Player> = Bukkit.getOnlinePlayers()) {
        val viewers = online.filter { it.openInventory.topInventory.holder is Crate }
        viewers.map { it.openInventory.topInventory.holder as Crate }.distinct().forEach { crate ->
            runCatching { crate.save() }.onFailure { SneakyMisc.getInstance().logger.severe("Could not save an open crate: $it") }
        }
        viewers.forEach { it.closeInventory() }
    }

    fun isDecoration(item: ItemStack?): Boolean =
        item?.itemMeta?.persistentDataContainer?.has(decorationKey, PersistentDataType.BYTE) == true

    private fun openCrate(player: Player): Crate? = player.openInventory.topInventory.holder as? Crate

    /** Whether the item in the player's main hand is a crate whose window is open. */
    fun holdsOpenCrate(player: Player): Boolean =
        openCrate(player)?.heldSlot == player.inventory.heldItemSlot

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
