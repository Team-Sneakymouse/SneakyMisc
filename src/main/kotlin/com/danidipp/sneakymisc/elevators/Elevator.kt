package com.danidipp.sneakymisc.elevators

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import net.kyori.adventure.text.format.NamedTextColor

class Elevator(val name: String, var style: String) {
    private val floors = linkedMapOf<String, ElevatorFloor>()

    private val restricted = linkedSetOf<String>()

    fun isRestricted(floorId: String): Boolean = floorId in restricted
    internal fun setRestricted(floorId: String, value: Boolean) { if (value) restricted.add(floorId) else restricted.remove(floorId) }
    fun restrictedFloorIds(): Set<String> = restricted

    fun getFloor(id: String): ElevatorFloor? = floors[id]

    /**
     * The floor a typed, linked or selected [label] means. A floor with exactly that label wins, so an old floor 1 beside
     * G stays its own floor. Then aliases apply (1 is G, 2B is B2), and B1 finds an old plain B.
     */
    fun findFloor(label: String): ElevatorFloor? {
        getFloor("$name-$label")?.let { return it }
        val canonical = ElevatorFloorLabels.canonical(label)
        return getFloor("$name-$canonical") ?: if (canonical == "B1") getFloor("$name-B") else null
    }
    fun getFloors(): Collection<ElevatorFloor> = floors.values
    internal fun addFloor(floor: ElevatorFloor) { floors[floor.id] = floor }
    internal fun removeFloor(floor: ElevatorFloor) { floors.remove(floor.id); restricted.remove(floor.id) }

    fun formatComponent(): Component = Component.text("Elevator $name", NamedTextColor.AQUA)
        .append(Component.text(" (style: $style)", NamedTextColor.GRAY)).appendNewline()
        .append(Component.join(JoinConfiguration.commas(true), floors.values.map { it.toComponent() }))
}
