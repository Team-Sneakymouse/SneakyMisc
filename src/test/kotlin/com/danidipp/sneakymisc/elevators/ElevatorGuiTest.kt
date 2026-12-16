package com.danidipp.sneakymisc.elevators

import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.inventory.*
import org.bukkit.inventory.*
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.plugin.Plugin
import org.bukkit.scheduler.BukkitScheduler
import org.bukkit.scheduler.BukkitTask
import org.mockito.Mockito.*
import kotlin.test.*

class ElevatorGuiTest {
    private fun scenario(action: (Fixture) -> Unit) {
        val module = mock(ElevatorsModule::class.java)
        val plugin = mock(Plugin::class.java)
        @Suppress("UNCHECKED_CAST")
        val travel = mock(ElevatorTravelCoordinator::class.java) as ElevatorTravelCoordinator<ElevatorFloor, ElevatorTransitCab>
        `when`(module.plugin).thenReturn(plugin)
        `when`(module.travel).thenReturn(travel)
        `when`(module.guis).thenReturn(mutableSetOf())
        val scheduler = mock(BukkitScheduler::class.java)
        val inventory = mock(Inventory::class.java)
        val view = mock(InventoryView::class.java)
        val player = mock(Player::class.java)
        val world = mock(World::class.java)
        val floor = ElevatorFloor("tower-2", ElevatorCab.at(Location(world, .5, 60.0, .5)), Elevator("tower", "stone"))
        `when`(player.location).thenReturn(Location(world, .5, 60.0, .5))
        `when`(player.openInventory).thenReturn(view)
        `when`(view.topInventory).thenReturn(inventory)
        `when`(view.player).thenReturn(player)
        `when`(inventory.size).thenReturn(54)
        `when`(inventory.viewers).thenReturn(listOf(player))
        val queued = mutableListOf<Runnable>()
        `when`(scheduler.runTask(eq(plugin), any(Runnable::class.java))).thenAnswer {
            queued.add(it.getArgument(1)); mock(BukkitTask::class.java)
        }
        val delays = mutableListOf<Long>()
        `when`(scheduler.runTaskLater(eq(plugin), any(Runnable::class.java), anyLong())).thenAnswer {
            delays.add(it.getArgument(2)); queued.add(it.getArgument(1)); mock(BukkitTask::class.java)
        }
        mockStatic(Bukkit::class.java).use { bukkit ->
            bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(scheduler)
            bukkit.`when`<Inventory> { Bukkit.createInventory(any(InventoryHolder::class.java), eq(54), any(Component::class.java)) }.thenReturn(inventory)
            mockConstruction(ItemStack::class.java) { item, _ ->
                `when`(item.itemMeta).thenReturn(mock(ItemMeta::class.java, RETURNS_DEEP_STUBS))
            }.use {
                val gui = ElevatorGUI(module, floor)
                `when`(inventory.holder).thenReturn(gui)
                val listener = ElevatorGUI.listener(module)
                action(Fixture(module, floor, gui, player, inventory, view, listener, queued, delays))
            }
        }
    }

    private class Fixture(
        val module: ElevatorsModule,
        val floor: ElevatorFloor,
        val gui: ElevatorGUI,
        val player: Player,
        val inventory: Inventory,
        val view: InventoryView,
        val listener: org.bukkit.event.Listener,
        val queued: MutableList<Runnable>,
        val delays: List<Long>,
    ) {
        fun click(slot: Int) {
            `when`(view.getInventory(slot)).thenReturn(inventory)
            `when`(view.convertSlot(slot)).thenReturn(slot)
            val event = InventoryClickEvent(view, InventoryType.SlotType.CONTAINER, slot, ClickType.LEFT, InventoryAction.PICKUP_ALL)
            listener.javaClass.getMethod("onClick", InventoryClickEvent::class.java).invoke(listener, event)
            assertTrue(event.isCancelled)
        }
        fun close() {
            listener.javaClass.getMethod("onClose", InventoryCloseEvent::class.java).invoke(listener, InventoryCloseEvent(view))
        }
        fun next() = queued.removeAt(0).run()
        /** The model most recently placed in [slot]. */
        fun shown(slot: Int): String? = modelName(
            mockingDetails(inventory).invocations.lastOrNull { it.method.name == "setItem" && it.arguments[0] == slot }?.arguments?.get(1) as ItemStack?
        )
    }

    @Test fun `two digit input evaluates automatically after the click event`() = scenario { f ->
        f.click(39) // 0
        assertTrue(f.queued.isEmpty())
        f.click(22) // 5
        verify(f.module, never()).select(f.player, f.floor, "5")
        f.next()
        verify(f.module).select(f.player, f.floor, "5")
    }

    @Test fun `successful selection locks the GUI but closes it after one second`() = scenario { f ->
        f.click(39)
        f.click(22)
        f.next()
        verify(f.module).select(f.player, f.floor, "5")
        verify(f.player, never()).closeInventory()
        assertEquals(listOf(20L), f.delays)
        f.click(12)
        assertEquals(1, f.queued.size)
        f.next()
        verify(f.player).closeInventory()
    }

    @Test fun `manual close during the delay is harmless`() = scenario { f ->
        f.click(39)
        f.click(22)
        f.next()
        f.close()
        `when`(f.view.topInventory).thenReturn(mock(Inventory::class.java))
        f.next()
        verify(f.player, never()).closeInventory()
    }

    @Test fun `arrival or manual close invalidates an already queued selection`() = scenario { f ->
        f.click(39)
        f.click(22)
        f.close()
        f.next()
        verify(f.module, never()).select(f.player, f.floor, "5")
    }

    @Test fun `ground and basement use the new bottom row and ignore old ground slot`() {
        scenario { f ->
            f.click(48) // Previous G slot is now inactive.
            assertTrue(f.queued.isEmpty())
            f.click(30) // Partial numeric input must not prevent G selection.
            f.click(40)
            f.next()
            verify(f.module).select(f.player, f.floor, "G")
        }
        scenario { f ->
            f.click(41) // B is a prefix, then one digit completes the basement.
            assertTrue(f.queued.isEmpty())
            assertEquals("display_b", f.shown(4))
            assertNull(f.shown(5))
            f.click(13) // 2
            assertEquals("display_2r", f.shown(5))
            f.next()
            verify(f.module).select(f.player, f.floor, "B2")
        }
    }

    @Test fun `numbered input shows left tens and right ones and zero one selects floor 1`() = scenario { f ->
        f.click(39) // 0
        assertEquals("display_0l", f.shown(4))
        f.click(12) // 1
        assertEquals("display_1r", f.shown(5))
        f.next()
        verify(f.module).select(f.player, f.floor, "1") // Elevator.findFloor makes it G.
    }

    @Test fun `B after a digit is ignored`() = scenario { f ->
        f.click(12) // 1
        f.click(41) // B
        assertEquals("display_1l", f.shown(4))
        f.click(13) // 2
        f.next()
        verify(f.module).select(f.player, f.floor, "12")
    }

    @Test fun `background stays in slot zero with no button models names or tooltips`() = scenario { f ->
        val placed = mockingDetails(f.inventory).invocations.filter { it.method.name == "setItem" }
        assertEquals(setOf(0, 4, 5), placed.map { it.arguments[0] }.toSet())
        val background = placed.single { it.arguments[0] == 0 }.arguments[1] as ItemStack
        verify(background.itemMeta).setItemModel(org.bukkit.NamespacedKey("lom", "elevator_gui"))
        assertEquals("gui", modelName(background))
        verify(background.itemMeta).setHideTooltip(true)
        assertTrue(mockingDetails(background.itemMeta).invocations.none {
            it.method.name in setOf("displayName", "customName") && it.arguments.isNotEmpty()
        })
        f.click(39)
        f.click(22)
        verify(f.inventory, times(1)).setItem(eq(0), any(ItemStack::class.java))
    }

    @Test fun `invalid selection resets but its delayed error cannot revive a closed GUI`() = scenario { f ->
        `when`(f.module.select(f.player, f.floor, "B0")).thenReturn("That floor does not exist.")
        f.click(41)
        f.click(39)
        f.next()
        verify(f.player).sendMessage("That floor does not exist.")
        assertEquals("display_x", f.shown(4))
        assertEquals("display_x", f.shown(5))
        f.close()
        f.next()
        f.click(12)
        assertTrue(f.queued.isEmpty())
        verify(f.module, times(1)).select(f.player, f.floor, "B0")
    }

    companion object {
        /** The `lom:elevator_gui` case set on a mocked item, or null for an empty slot. */
        fun modelName(item: ItemStack?): String? {
            if (item == null) return null
            val call = mockingDetails(item.itemMeta.customModelDataComponent).invocations.lastOrNull { it.method.name == "setStrings" }
            return (call?.arguments?.get(0) as List<*>?)?.single() as String?
        }
    }
}
