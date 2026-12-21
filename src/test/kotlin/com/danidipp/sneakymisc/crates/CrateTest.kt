package com.danidipp.sneakymisc.crates

import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame
import org.bukkit.entity.Shulker
import org.mockito.Mockito.*

class CrateTest {
    private val uuid = UUID.randomUUID()

    @Suppress("UNCHECKED_CAST")
    private val crates = field("crates").get(null) as MutableMap<UUID, Crate>

    private fun field(name: String) = Crate::class.java.getDeclaredField(name).apply { isAccessible = true }

    private fun shulker(): Shulker = mock(Shulker::class.java).also { `when`(it.uniqueId).thenReturn(uuid) }

    @AfterTest
    fun cleanUp() {
        crates.remove(uuid)
    }

    @Test
    fun `a crate is forgotten once its shulker was reloaded with its chunk`() {
        val before = shulker()
        val crate = mock(Crate::class.java)
        field("shulker").set(crate, before)
        crates[uuid] = crate

        assertSame(crate, Crate.get(before))
        assertNull(Crate.get(shulker()))
        assertNull(crates[uuid])
    }
}
