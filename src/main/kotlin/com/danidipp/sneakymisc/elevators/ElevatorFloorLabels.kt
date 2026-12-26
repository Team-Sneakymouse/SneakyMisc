package com.danidipp.sneakymisc.elevators

/**
 * Elevator floor labels: G (ground, also floor 1), 2–99, and B, the only basement.
 * Floor 0 does not exist and 1 is G, except on floors saved before these rules: see [isLegacy].
 */
internal object ElevatorFloorLabels {
    private val numbered = Regex("[2-9]|[1-9][0-9]")
    private val legacy = setOf("0", "1")

    const val RULE = "Floor must be G, B, or 2 through 99 (without leading zeros)"

    fun isCanonical(label: String): Boolean = label == "G" || label == "B" || label.matches(numbered)

    /**
     * Labels that could be created before 2026-10-30, when 0 and 1 were floors of their own above G or beside it.
     * elevators.yml still loads them under their old name, because linked item frames and restricted-floor permissions
     * refer to it, but no new floor can be given one.
     */
    fun isLegacy(label: String): Boolean = label in legacy

    /** Whether elevators.yml may contain [label], after [renamed]. */
    fun isStored(label: String): Boolean = isCanonical(label) || isLegacy(label)

    /** The basement was called B1 from 2026-10-30 to 2026-12-26. Every other label is returned unchanged. */
    fun renamed(label: String): String = if (label == "B1") "B" else label

    /** The ID a floor had while the basement was called B1, or null if [id] is not a basement. */
    fun formerId(id: String): String? = if (id.endsWith("-B")) "${id}1" else null

    /** Converts aliases (1 → G, B1 → B) to the stored label. Unknown labels are returned unchanged. */
    fun canonical(label: String): String = if (label == "1") "G" else renamed(label)

    /** Applies [canonical] to the label part of an `<elevator>-<label>` ID. */
    fun canonicalId(id: String): String {
        if (!id.contains('-')) return id
        return "${id.substringBeforeLast('-')}-${canonical(id.substringAfterLast('-'))}"
    }
}
