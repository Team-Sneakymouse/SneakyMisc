package com.danidipp.sneakymisc.crates

import kotlin.test.Test
import kotlin.test.assertEquals
import org.bukkit.event.inventory.InventoryAction

class HeldCrateLockTest {
    private val locked = 2

    private data class Click(
        val name: String,
        val playerSlot: Int?,
        val action: InventoryAction,
        val blocked: Boolean,
        val hotbarButton: Int = -1,
        val lockedSlotMatchesCursor: Boolean = false,
    )

    @Test
    fun `clicks that would move the crate out of its slot are blocked`() {
        val cases = listOf(
            Click("pick up the crate", locked, InventoryAction.PICKUP_ALL, blocked = true),
            Click("ctrl-drop the crate", locked, InventoryAction.DROP_ALL_SLOT, blocked = true),
            Click("offhand key over the crate", locked, InventoryAction.HOTBAR_SWAP, blocked = true),
            Click("number key targets the crate", 30, InventoryAction.HOTBAR_SWAP, blocked = true, hotbarButton = locked),
            Click("number key targets another slot", 30, InventoryAction.HOTBAR_SWAP, blocked = false, hotbarButton = 4),
            Click("click another player slot", 3, InventoryAction.PICKUP_ALL, blocked = false),
            Click("click in the crate GUI", null, InventoryAction.PICKUP_ALL, blocked = false),
            Click("double-click collects from the crate slot", 10, InventoryAction.COLLECT_TO_CURSOR, blocked = true,
                lockedSlotMatchesCursor = true),
            Click("double-click with nothing similar in the crate slot", 10, InventoryAction.COLLECT_TO_CURSOR,
                blocked = false),
            Click("similar cursor without a double-click", 10, InventoryAction.PLACE_ALL, blocked = false,
                lockedSlotMatchesCursor = true),
        )
        for (case in cases) {
            val blocked = HeldCrateLock.blocksClick(
                locked, case.playerSlot, case.hotbarButton, case.action, case.lockedSlotMatchesCursor,
            )
            assertEquals(case.blocked, blocked, case.name)
        }
    }

    @Test
    fun `drags over the crate slot are blocked`() {
        val cases = mapOf(
            listOf(locked) to true,
            listOf(1, locked, 3) to true,
            listOf(1, 3, 20) to false,
            emptyList<Int>() to false,
        )
        for ((slots, blocked) in cases) {
            assertEquals(blocked, HeldCrateLock.blocksDrag(locked, slots), "drag over $slots")
        }
    }
}
