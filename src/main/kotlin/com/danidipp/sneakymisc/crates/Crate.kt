package com.danidipp.sneakymisc.crates

import com.danidipp.sneakymisc.SneakyMisc
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.Tag
import org.bukkit.block.BlockFace
import org.bukkit.block.ShulkerBox
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.entity.Shulker
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.PlayerInventory
import org.bukkit.inventory.meta.BlockStateMeta
import java.util.UUID

class Crate : InventoryHolder {
    companion object {
        private val crates: MutableMap<UUID, Crate> = mutableMapOf()

        val listener: Listener = object : Listener {
            @EventHandler
            fun onShulkerDeath(event: EntityDeathEvent) {
                val shulker = event.entity as? Shulker ?: return
                if (!shulker.scoreboardTags.contains(CrateUtils.ENTITY_TAG)) return

                val crate = of(shulker)
                event.drops.clear()
                event.droppedExp = 0
                crate.poof()
            }

            @EventHandler(ignoreCancelled = true)
            fun onShulkerBoxPlace(event: BlockPlaceEvent) {
                if (!Tag.SHULKER_BOXES.isTagged(event.block.type)) return
                event.isCancelled = true
                if (CrateGui.holdsOpenCrate(event.player)) return
                val prepared = CrateMigration.prepare(event.itemInHand)
                if (prepared.resolution.definitionOrNull(event.player) == null) return
                val item = prepared.item.clone().apply { amount = 1 }
                Crate(item, event.block.location, event.player.facing)

                if (event.player.gameMode != GameMode.CREATIVE) {
                    val remainder = prepared.item.clone().apply { amount -= 1 }
                    event.player.inventory.setItem(event.hand, remainder)
                } else if (prepared.item !== event.itemInHand) {
                    event.player.inventory.setItem(event.hand, prepared.item)
                }
            }

            @EventHandler
            fun onCrateInteract(event: PlayerInteractEntityEvent) {
                if (event.hand != EquipmentSlot.HAND) return
                val shulker = event.rightClicked as? Shulker ?: return
                if (!shulker.scoreboardTags.contains(CrateUtils.ENTITY_TAG)) return

                event.isCancelled = true
                val crate = of(shulker)
                if (crate.migratePlaced().definitionOrNull(event.player) == null) return
                if (crate.isValid(event.player)) event.player.openInventory(crate.inventory)
            }

            @EventHandler
            fun onHit(event: PrePlayerAttackEntityEvent) {
                val shulker = event.attacked as? Shulker ?: return
                if (!shulker.scoreboardTags.contains(CrateUtils.ENTITY_TAG)) return

                val crate = of(shulker)
                crate.migratePlaced().definitionOrNull(event.player)
                Bukkit.getScheduler().runTask(SneakyMisc.getInstance(), Runnable {
                    if (shulker.isValid) crate.poof()
                })
            }
        }

        /**
         * The crate for this placed shulker. A placed crate comes back from a chunk reload as a new entity with the same
         * UUID, so a stored crate made for the old entity is replaced by one that works on the shulker in the world.
         */
        fun of(shulker: Shulker): Crate {
            crates[shulker.uniqueId]?.takeIf { it.isCurrent(shulker) }?.let { return it }
            crates.remove(shulker.uniqueId)
            return Crate(shulker)
        }

        fun get(uuid: UUID): Crate? = crates[uuid]

        fun get(backpack: Any): Crate? {
            val sourceId = backpackSourceId(backpack) ?: return null
            return crates[UUID(0L, sourceId.toLong())]
        }

        fun forget(backpack: Any) {
            val sourceId = backpackSourceId(backpack) ?: return
            crates.remove(UUID(0L, sourceId.toLong()))
        }

        // CMI's backpack stays reflective, like in CrateGui.registerExternalEvents: CMI has no public Maven artifact.
        // Without getPlayer or getShulkerBox the backpack doesn't open as a crate. Without getSourceId it opens, but
        // isn't kept in [crates].
        private fun backpackSourceId(backpack: Any): Int? {
            val sourceId = runCatching { backpack.javaClass.getMethod("getSourceId").invoke(backpack) }.getOrNull()
            return (sourceId as? Number)?.toInt()
        }

        private fun backpackPlayer(backpack: Any): Player? = runCatching {
            backpack.javaClass.getMethod("getPlayer").invoke(backpack) as? Player
        }.getOrNull()

        private fun backpackShulkerBox(backpack: Any): ItemStack? = runCatching {
            backpack.javaClass.getMethod("getShulkerBox").invoke(backpack) as? ItemStack
        }.getOrNull()
    }

    private val type: CrateType
    private var inventoryInternal: Inventory
    private var backpack: Any?
    private var shulker: Shulker?
    private var itemDisplay: ItemDisplay?

    /** The hotbar slot of a crate opened from the hand, while its window is open. The crate item stays in it. */
    var heldSlot: Int? = null
        private set

    constructor(backpack: Any) {
        type = CrateType.BACKPACK
        inventoryInternal = inventoryFromShulkerBox(backpackShulkerBox(backpack))
            ?: Bukkit.createInventory(this, 36, Component.text("Crate"))
        this.backpack = backpack
        shulker = null
        itemDisplay = null
        val sourceId = backpackSourceId(backpack)
        if (sourceId != null) crates[UUID(0L, sourceId.toLong())] = this
    }

    constructor(item: ItemStack, location: Location, direction: BlockFace) {
        type = CrateType.SHULKER
        backpack = null
        itemDisplay = null
        item.amount = 1
        val itemMeta = item.itemMeta
        val name = if (itemMeta.hasDisplayName()) itemMeta.displayName() else null
        inventoryInternal = inventoryFromShulkerBox(item)
            ?: Bukkit.createInventory(this, 36, Component.text("Crate"))

        val createdShulker = CrateUtils.summonShulker(location, name, null)
        shulker = createdShulker
        createdShulker.equipment.setHelmet(item, true)
        createdShulker.equipment.helmetDropChance = 1.0f
        itemDisplay = CrateUtils.summonItemDisplay(location, direction, item)
        crates[createdShulker.uniqueId] = this
    }

    constructor(shulker: Shulker) {
        type = CrateType.SHULKER
        this.shulker = shulker
        backpack = null
        itemDisplay = shulker.getNearbyEntities(0.5, 0.5, 0.5)
            .asSequence()
            .filterIsInstance<ItemDisplay>()
            .firstOrNull { it.scoreboardTags.contains(CrateUtils.ENTITY_TAG) }

        val item = shulker.equipment.helmet
        if (item.type == Material.AIR) {
            SneakyMisc.getInstance().logger.severe("Shulker at ${shulker.location} has no helmet!")
            inventoryInternal = Bukkit.createInventory(this, 36, Component.text("Crate"))
        } else {
            inventoryInternal = inventoryFromShulkerBox(item) ?: run {
                SneakyMisc.getInstance().logger.severe("Couldn't get inventory from shulker at ${shulker.location}")
                Bukkit.createInventory(this, 36, Component.text("Crate"))
            }
            crates[shulker.uniqueId] = this
        }
    }

    fun isValid(player: Player? = null): Boolean {
        return resolution.definitionOrNull(player) != null && hasSource()
    }

    /** Remembers which hotbar slot this crate was opened from, so [save] writes back to that slot. */
    fun lockHeldSlot(player: Player) {
        if (type == CrateType.BACKPACK) heldSlot = player.inventory.heldItemSlot
    }

    fun unlockHeldSlot() {
        heldSlot = null
    }

    /** Whether this crate works on this shulker entity, and not on one that was unloaded with its chunk. */
    fun isCurrent(shulker: Shulker): Boolean = this.shulker === shulker

    /** The slot holding the crate item a backpack crate was opened from: the locked slot, else the main hand. */
    private fun sourceSlot(inventory: PlayerInventory): Int = heldSlot ?: inventory.heldItemSlot

    fun replaceBackpackItem(item: ItemStack) {
        check(inventoryInternal.viewers.isEmpty()) { "Cannot replace an open backpack." }
        val source = backpack ?: return
        // By reflection too. Without the method this throws, and CMI keeps the old item.
        source.javaClass.getMethod("setShulkerBox", ItemStack::class.java).invoke(source, item)
        forget(source)
    }

    private fun migratePlaced(): CrateResolution {
        val original = resolution
        if (original is CrateResolution.Success || type != CrateType.SHULKER) return original
        if (inventoryInternal.viewers.isNotEmpty()) return CrateResolution.Failure("Close the crate before migrating it.")
        val source = shulker?.equipment?.helmet ?: return original
        val prepared = CrateMigration.prepare(source)
        if (prepared.item !== source) {
            shulker?.equipment?.setHelmet(prepared.item, true)
            shulker?.color = null
            shulker?.customName(prepared.item.itemMeta.displayName())
            itemDisplay?.setItemStack(prepared.item)
            inventoryInternal = inventoryFromShulkerBox(prepared.item) ?: inventoryInternal
        }
        return prepared.resolution
    }

    private fun hasSource(): Boolean {
        if (type == CrateType.SHULKER) return shulker?.isValid == true

        val backpack = backpack ?: return false
        val player = backpackPlayer(backpack) ?: return false
        val itemInHand = player.inventory.getItem(sourceSlot(player.inventory)) ?: ItemStack.empty()
        val expected = backpackShulkerBox(backpack)
        return when {
            !Tag.SHULKER_BOXES.isTagged(itemInHand.type) -> {
                SneakyMisc.getInstance().logger.warning("Player ${player.name} has no shulkerbox in main hand!")
                false
            }
            expected == null || itemInHand != expected -> {
                SneakyMisc.getInstance().logger.warning("Player ${player.name} has different shulkerbox in main hand!")
                false
            }
            else -> true
        }
    }

    private fun inventoryFromShulkerBox(item: ItemStack?): Inventory? {
        if (item == null || !Tag.SHULKER_BOXES.isTagged(item.type)) {
            SneakyMisc.getInstance().logger.warning("Requested inventory from non-shulkerbox item!")
            return null
        }
        val itemMeta = item.itemMeta
        val shulkerBox = (itemMeta as? BlockStateMeta)?.blockState as? ShulkerBox
        if (shulkerBox == null) {
            SneakyMisc.getInstance().logger.warning("Requested inventory from non-shulkerbox item!")
            return null
        }

        val name = itemMeta.displayName() ?: Component.translatable(item.type.translationKey())
        val inventory = Bukkit.createInventory(this, 36, name)
        val definition = CrateDefinitions.resolve(item).definitionOrNull()
        definition?.let { inventory.maxStackSize = it.maxStackSize }
        val oldContents = shulkerBox.inventory.contents
        val contents = arrayOfNulls<ItemStack>(36)
        for (slot in contents.indices) {
            if (slot < oldContents.size) contents[slot] = oldContents[slot]
            if (contents[slot] == null) contents[slot] = CrateGui.getFiller(slot, definition)
        }
        inventory.contents = contents
        return inventory
    }

    fun save() {
        if (type == CrateType.BACKPACK && !hasSource()) return
        val contents = inventoryInternal.contents
            .take(27)
            .map { stack ->
                stack?.takeUnless(CrateGui::isDecoration)
            }
            .toTypedArray()

        val item = if (type == CrateType.BACKPACK) {
            backpack?.let(::backpackShulkerBox)
        } else {
            shulker?.equipment?.helmet
        }

        if (item != null && Tag.SHULKER_BOXES.isTagged(item.type)) {
            val itemMeta = item.itemMeta as? BlockStateMeta
            val shulkerState = itemMeta?.blockState as? ShulkerBox
            if (itemMeta != null && shulkerState != null) {
                shulkerState.inventory.contents = contents
                shulkerState.update()
                itemMeta.blockState = shulkerState
                item.itemMeta = itemMeta

                if (type == CrateType.BACKPACK) {
                    backpack?.let(::backpackPlayer)?.inventory?.let { it.setItem(sourceSlot(it), item) }
                } else {
                    shulker?.equipment?.setHelmet(item, true)
                }
            } else {
                val locationDescription = if (type == CrateType.BACKPACK) {
                    backpack?.let(::backpackPlayer)?.name?.let { "$it's backpack" } ?: "unknown backpack"
                } else {
                    shulker?.location.toString()
                }
                SneakyMisc.getInstance().logger.severe("Non-shulkerbox item in Shulker at $locationDescription!")
                CrateUtils.trySaveContents(contents, uuid.toString())
            }
        } else {
            SneakyMisc.getInstance().logger.severe("Non-shulkerbox item in Shulker at $location!")
        }
    }

    fun poof() {
        if (type == CrateType.BACKPACK) {
            val player = backpack?.let(::backpackPlayer)
            SneakyMisc.getInstance().logger.severe("Poof: ${player?.name} tried to poof a backpack!")
            player?.sendMessage(Component.text("You can't poof a backpack!", NamedTextColor.RED))
            return
        }

        inventoryInternal.viewers.toList().forEach { it.closeInventory() }
        val item = shulkerBox
        val shulker = shulker
        if (item != null && shulker != null) {
            shulker.world.dropItem(shulker.location, item)
            crates.remove(shulker.uniqueId)
            itemDisplay?.remove()
            shulker.world.playSound(shulker.location, Sound.ENTITY_CHICKEN_EGG, SoundCategory.BLOCKS, 1.0f, 0.5f)
            shulker.remove()
        } else {
            SneakyMisc.getInstance().logger.severe("Poof: Can't get shulkerbox item!")
        }
    }

    override fun getInventory(): Inventory = inventoryInternal

    val shulkerBox: ItemStack?
        get() {
            save()
            return if (type == CrateType.BACKPACK) {
                backpack?.let(::backpackShulkerBox)
            } else {
                shulker?.equipment?.helmet
            }
        }

    val definition: CrateDefinition?
        get() = resolution.definitionOrNull()

    private val resolution: CrateResolution
        get() = CrateDefinitions.resolve(
            if (type == CrateType.BACKPACK) backpack?.let(::backpackShulkerBox)
            else shulker?.equipment?.helmet,
        )

    val location: Location
        get() = if (type == CrateType.BACKPACK) {
            backpack?.let(::backpackPlayer)?.location ?: Bukkit.getWorlds()[0].spawnLocation
        } else {
            shulker?.location ?: Bukkit.getWorlds()[0].spawnLocation
        }

    val uuid: UUID
        get() = if (type == CrateType.BACKPACK) {
            UUID(0L, (backpack?.let(::backpackSourceId) ?: 0).toLong())
        } else {
            shulker?.uniqueId ?: UUID.randomUUID()
        }
}
