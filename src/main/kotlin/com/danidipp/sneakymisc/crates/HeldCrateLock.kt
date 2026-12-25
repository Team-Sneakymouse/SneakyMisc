package com.danidipp.sneakymisc.crates

import org.bukkit.event.inventory.InventoryAction

/**
 * A crate opened from the hand stays in its hotbar slot while its window is open, because its contents are only
 * written back to that slot on close. These rules say which inventory actions would move it. Slots are player
 * inventory slots (hotbar 0 to 8), not raw view slots.
 */
internal object HeldCrateLock {
    /**
     * @param playerSlot the clicked slot when the click is in the player's inventory, null when it is in the crate GUI
     * @param hotbarButton the number key pressed, or -1
     * @param lockedSlotMatchesCursor whether the item in [lockedSlot] is similar to the cursor, which a double-click
     *   would collect from it
     */
    fun blocksClick(
        lockedSlot: Int,
        playerSlot: Int?,
        hotbarButton: Int,
        action: InventoryAction,
        lockedSlotMatchesCursor: Boolean,
    ): Boolean = playerSlot == lockedSlot || hotbarButton == lockedSlot ||
        (action == InventoryAction.COLLECT_TO_CURSOR && lockedSlotMatchesCursor)

    /** @param playerSlots the player inventory slots the drag spreads items over */
    fun blocksDrag(lockedSlot: Int, playerSlots: Collection<Int>): Boolean = lockedSlot in playerSlots
}
