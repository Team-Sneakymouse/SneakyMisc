package com.danidipp.sneakymisc.elevators

/**
 * Keypad entry of numbered floors: two digits (tens, then ones). `01` is floor 1, which [Elevator.findFloor] turns into
 * G unless the elevator has an old floor 1 of its own. Empty input never inherits the current floor.
 */
internal class ElevatorFloorInput {
    var tens: Int? = null
        private set
    var ones: Int? = null
        private set

    fun digit(value: Int): String? {
        require(value in 0..9)
        if (ones != null) return null
        if (tens == null) {
            tens = value
            return null
        }
        ones = value
        return (tens!! * 10 + value).toString()
    }

    fun reset() { tens = null; ones = null }
}
