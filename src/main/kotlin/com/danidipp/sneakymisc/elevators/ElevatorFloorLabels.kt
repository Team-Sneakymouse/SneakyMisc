package com.danidipp.sneakymisc.elevators

/**
 * Elevator floor labels: G (ground, also floor 1), 2–99, and basements B1–B9.
 * Floor 0, plain B, and B0 do not exist, except on floors saved before these rules: see [isLegacy].
 */
internal object ElevatorFloorLabels {
    private val numbered = Regex("[2-9]|[1-9][0-9]")
    private val basement = Regex("B[1-9]")
    private val legacy = setOf("0", "1", "B")
    private val reversedBasement = Regex("([1-9])B")

    const val RULE = "Floor must be G, 2 through 99, or B1 through B9 (without leading zeros)"

    fun isCanonical(label: String): Boolean = label == "G" || label.matches(numbered) || label.matches(basement)

    /**
     * Labels that could be created before 2026-10-30, when 0 and 1 were floors of their own above G or beside it and B
     * was the only basement. elevators.yml still loads them under their old name, because linked item frames and
     * restricted-floor permissions refer to it, but no new floor can be given one.
     */
    fun isLegacy(label: String): Boolean = label in legacy

    /** Whether elevators.yml may contain [label]. */
    fun isStored(label: String): Boolean = isCanonical(label) || isLegacy(label)

    /** Converts aliases (1 → G, 2B → B2) to the stored label. Unknown labels are returned unchanged. */
    fun canonical(label: String): String = when {
        label == "1" -> "G"
        label.matches(reversedBasement) -> "B${label[0]}"
        else -> label
    }

    /** Applies [canonical] to the label part of an `<elevator>-<label>` ID. */
    fun canonicalId(id: String): String {
        if (!id.contains('-')) return id
        return "${id.substringBeforeLast('-')}-${canonical(id.substringAfterLast('-'))}"
    }
}
