package com.danidipp.sneakymisc.leaderboards

import com.sneakyvariables.api.Scope
import com.sneakyvariables.api.VariableDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PendingLeaderboardsTest {
    private val defined = mutableMapOf<String, VariableDefinition>()
    private val bounty = LeaderboardConfig("bounty", LeaderboardType.CHARACTER, "bankBounty", listOf("bounty1", "bounty2"))
    private val score = LeaderboardConfig("score", LeaderboardType.PLAYER, "leaderboardScore", listOf("leaderboard1"))

    private fun number(name: String) {
        defined[name] = VariableDefinition.number(name, Scope.PLAYER).build()
    }

    private fun string(name: String, scope: Scope = Scope.GLOBAL) {
        defined[name] = VariableDefinition.string(name, scope).build()
    }

    @Test
    fun `a leaderboard starts once, when its variables are defined late`() {
        val pending = PendingLeaderboards(listOf(bounty, score), defined::get)
        assertEquals(emptyList(), pending.takeReady())
        assertEquals(2, pending.problems().size)

        number("bankBounty")
        string("bounty1")
        assertEquals(emptyList(), pending.takeReady())

        string("bounty2")
        assertEquals(listOf(bounty), pending.takeReady())
        assertEquals(emptyList(), pending.takeReady())
        assertEquals(
            listOf("Leaderboard 'score': Variable 'leaderboardScore' not found (or not a number)"),
            pending.problems(),
        )

        number("leaderboardScore")
        string("leaderboard1")
        assertEquals(listOf(score), pending.takeReady())
        assertEquals(emptyList(), pending.problems())
    }

    @Test
    fun `variables of the wrong kind or scope don't count`() {
        val pending = PendingLeaderboards(listOf(score), defined::get)
        string("leaderboardScore")
        string("leaderboard1")
        assertEquals(emptyList(), pending.takeReady())

        number("leaderboardScore")
        string("leaderboard1", Scope.PLAYER)
        assertEquals(emptyList(), pending.takeReady())
        assertEquals(
            listOf("Leaderboard 'score': Display variable 'leaderboard1' not found (need global string)"),
            pending.problems(),
        )
    }

    @Test
    fun `only development servers keep their scores to themselves`() {
        assertTrue(isDevServer("dev-main"))
        assertTrue(isDevServer("lom-dev"))
        assertFalse(isDevServer("main"))
        assertFalse(isDevServer("devon"))
        assertFalse(isDevServer(null))
    }
}
