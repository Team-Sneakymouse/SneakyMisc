package com.danidipp.sneakymisc.leaderboards

import com.sneakyvariables.api.Kind
import com.sneakyvariables.api.Scope
import com.sneakyvariables.api.VariableDefinition

/** The configured leaderboards whose variables don't all exist yet. */
internal class PendingLeaderboards(
    configs: List<LeaderboardConfig>,
    private val definition: (String) -> VariableDefinition?,
) {
    private val pending = configs.toMutableList()

    /** Removes and returns the leaderboards that can start now, so each one is started once. */
    fun takeReady(): List<LeaderboardConfig> {
        val ready = pending.filter { problem(it) == null }
        pending.removeAll(ready)
        return ready
    }

    /** What each leaderboard that is still waiting is missing. */
    fun problems(): List<String> = pending.mapNotNull { config ->
        problem(config)?.let { "Leaderboard '${config.name}': $it" }
    }

    private fun problem(config: LeaderboardConfig): String? {
        val value = definition(config.valueVariable)
        if (value == null || !value.kind().isNumber) {
            return "Variable '${config.valueVariable}' not found (or not a number)"
        }
        val badDisplay = config.displayVariables.firstOrNull { name ->
            val display = definition(name)
            display == null || display.kind() != Kind.STRING || display.scope() != Scope.GLOBAL
        } ?: return null
        return "Display variable '$badDisplay' not found (need global string)"
    }
}
