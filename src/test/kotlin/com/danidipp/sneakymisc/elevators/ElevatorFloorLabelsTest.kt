package com.danidipp.sneakymisc.elevators

import kotlin.test.*

class ElevatorFloorLabelsTest {
    @Test fun `only G B and 2 to 99 are canonical labels`() {
        for (label in listOf("G", "2", "9", "10", "99", "B")) assertTrue(ElevatorFloorLabels.isCanonical(label), label)
        for (label in listOf("0", "1", "B0", "B1", "B2", "B10", "01", "02", "100", "-1", "g", "b1", "1B", "GG", "")) {
            assertFalse(ElevatorFloorLabels.isCanonical(label), label)
        }
    }

    @Test fun `floors saved as 0 and 1 still load`() {
        for (label in listOf("0", "1", "B", "G", "2")) assertTrue(ElevatorFloorLabels.isStored(label), label)
        for (label in listOf("B0", "B2", "B10", "01", "100", "1B", "g", "")) assertFalse(ElevatorFloorLabels.isStored(label), label)
    }

    @Test fun `aliases map 1 to G and B1 to B`() {
        assertEquals("G", ElevatorFloorLabels.canonical("1"))
        assertEquals("B", ElevatorFloorLabels.canonical("B1"))
        assertEquals("B2", ElevatorFloorLabels.canonical("B2"))
        assertEquals("12", ElevatorFloorLabels.canonical("12"))
        assertEquals("tower-G", ElevatorFloorLabels.canonicalId("tower-1"))
        assertEquals("tower-B", ElevatorFloorLabels.canonicalId("tower-B1"))
        assertEquals("tower", ElevatorFloorLabels.canonicalId("tower"))
    }
}
