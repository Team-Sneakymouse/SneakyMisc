package com.danidipp.sneakymisc.recipes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VanillaRecipesBootstrapSupportTest {
    @Test
    fun `recipes are allowed by what they do and keep their contents`() {
        val vanilla = mapOf(
            "dyed" to """{"type":"minecraft:crafting_dye","result":{"id":"minecraft:leather_boots"}}""",
            "map" to """{"type":"minecraft:crafting_transmute","result":{"id":"minecraft:filled_map"}}""",
            "bundle" to """{"type":"minecraft:crafting_transmute","result":{"id":"minecraft:black_bundle"}}""",
            "trim_template" to """{"type":"minecraft:crafting_shaped","result":{"count":2,"id":"minecraft:bolt_armor_trim_smithing_template"}}""",
            "netherite_template" to """{"type":"minecraft:crafting_shaped","result":{"count":2,"id":"minecraft:netherite_upgrade_smithing_template"}}""",
            "repair" to """{"type":"minecraft:crafting_special_repairitem"}""",
        )

        val selection = VanillaRecipesBootstrapSupport.select(vanilla)

        assertEquals(vanilla.filterKeys { it in setOf("dyed", "map", "trim_template") }, selection.entries)
    }

    @Test
    fun `an allowed kind that matches nothing is reported`() {
        val vanilla = mapOf("dyed" to """{"type":"minecraft:crafting_dye","result":{"id":"minecraft:leather_boots"}}""")

        val unmatched = VanillaRecipesBootstrapSupport.select(vanilla).unmatched

        assertTrue("banner copying" in unmatched)
        assertFalse("armor dyeing" in unmatched)
    }
}
