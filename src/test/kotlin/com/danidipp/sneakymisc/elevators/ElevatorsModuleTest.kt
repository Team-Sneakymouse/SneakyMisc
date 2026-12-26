package com.danidipp.sneakymisc.elevators

import com.sneakyplots.api.SneakyPlotsApi
import java.nio.file.Files
import java.util.UUID
import java.util.function.Function
import java.util.logging.Logger
import kotlin.test.*
import org.bukkit.*
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.block.Block
import org.bukkit.block.data.type.Light
import org.bukkit.entity.Player
import org.bukkit.entity.ItemFrame
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import org.bukkit.scheduler.BukkitScheduler
import org.bukkit.scheduler.BukkitTask
import org.mockito.Mockito.*

class ElevatorsModuleTest {
    private class Fixture {
        val doors = mockConstruction(ElevatorDoors::class.java)
        val directory = Files.createTempDirectory("elevator-test").toFile()
        val plugin = mock(Plugin::class.java)
        val world = mock(World::class.java)
        val scheduler = mock(BukkitScheduler::class.java)
        val pluginManager = mock(org.bukkit.plugin.PluginManager::class.java)
        val particleTicks = mutableListOf<Runnable>()
        val particleTasks = mutableListOf<BukkitTask>()
        val callbacks = mutableListOf<Runnable>()
        val accounts = mutableListOf<Player>()
        val blocks = mutableMapOf<Triple<Int, Int, Int>, Block>()
        val logger = Logger.getLogger("elevators-test")
        init {
            `when`(plugin.dataFolder).thenReturn(directory)
            // No other plugin is enabled, so elevator music is the resource pack sound unless a test replaces rideMusic.
            val server = mock(Server::class.java)
            `when`(plugin.server).thenReturn(server)
            `when`(server.pluginManager).thenReturn(pluginManager)
            `when`(world.name).thenReturn("world")
            `when`(world.key()).thenReturn(net.kyori.adventure.key.Key.key("minecraft:overworld"))
            `when`(world.minHeight).thenReturn(-64)
            `when`(world.maxHeight).thenReturn(320)
            `when`(world.players).thenAnswer { accounts.toList() }
            `when`(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer {
                blocks.getOrPut(Triple(it.getArgument(0), it.getArgument(1), it.getArgument(2))) {
                    mock(Block::class.java).also { block -> `when`(block.type).thenReturn(Material.AIR) }
                }
            }
            val chunk = mock(Chunk::class.java)
            `when`(world.getChunkAt(anyInt(), anyInt())).thenReturn(chunk)
            `when`(scheduler.runTaskLater(eq(plugin), any(Runnable::class.java), anyLong())).thenAnswer {
                callbacks.add(it.getArgument(1)); mock(BukkitTask::class.java)
            }
            `when`(scheduler.runTaskTimer(eq(plugin), any(Runnable::class.java), anyLong(), anyLong())).thenAnswer {
                particleTicks.add(it.getArgument(1))
                mock(BukkitTask::class.java).also { task -> particleTasks.add(task) }
            }
            `when`(scheduler.runTaskAsynchronously(eq(plugin), any(Runnable::class.java))).thenAnswer {
                asyncTasks.add(it.getArgument(1)); mock(BukkitTask::class.java)
            }
            `when`(scheduler.runTask(eq(plugin), any(Runnable::class.java))).thenAnswer {
                mainTasks.add(it.getArgument(1)); mock(BukkitTask::class.java)
            }
        }
        val asyncTasks = mutableListOf<Runnable>()
        val mainTasks = mutableListOf<Runnable>()
        /** Runs a complete reload: the off-thread read, then the server-thread apply. Returns the reported outcome. */
        fun reload(module: ElevatorsModule): String {
            val results = mutableListOf<String>()
            module.reload { results.add(it) }
            asyncTasks.removeAt(0).run()
            mainTasks.removeAt(0).run()
            return results.single()
        }
        /** Rewrites one value in the saved elevators.yml, as a hand edit would. */
        fun editConfig(path: String, value: Any?) {
            val file = directory.resolve("elevators.yml")
            YamlConfiguration.loadConfiguration(file).apply { set(path, value) }.save(file)
        }
        fun player(position: Location): Player {
            val player = mock(Player::class.java)
            var current = position
            `when`(player.uniqueId).thenReturn(UUID.randomUUID())
            `when`(player.gameMode).thenReturn(GameMode.ADVENTURE)
            `when`(player.location).thenAnswer { current.clone() }
            `when`(player.teleport(any(Location::class.java))).thenAnswer { current = it.getArgument(0); true }
            accounts.add(player)
            return player
        }
        /** Places a light block whose level reads back what was last written. */
        fun light(x: Int, y: Int, z: Int, level: Int): Light {
            var current = level
            val data = mock(Light::class.java)
            `when`(data.level).thenAnswer { current }
            doAnswer { current = it.getArgument(0); null }.`when`(data).level = anyInt()
            val block = mock(Block::class.java)
            `when`(block.type).thenReturn(Material.LIGHT)
            `when`(block.blockData).thenReturn(data)
            blocks[Triple(x, y, z)] = block
            return data
        }
        fun floor(module: ElevatorsModule, label: String, x: Double, y: Double = 60.0): ElevatorFloor {
            val floor = mock(ElevatorFloor::class.java)
            val elevator = module.getElevator("tower")!!
            val cab = ElevatorCab.at(Location(world, x, y, .5))
            `when`(floor.id).thenReturn("tower-$label")
            `when`(floor.elevator).thenReturn(elevator)
            `when`(floor.cab).thenReturn(cab)
            `when`(floor.location).thenReturn(cab.location)
            elevator.addFloor(floor)
            return floor
        }
    }

    @Test fun `new setup persists style tags and locations but no travel or recovery state`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld("world") }.thenReturn(f.world)
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                val module = ElevatorsModule(f.logger, f.plugin)
                module.createElevator("tower", "stone")
                module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5, 90f, 0f))
                val config = YamlConfiguration.loadConfiguration(f.directory.resolve("elevators.yml"))
                assertEquals(setOf("version", "elevators", "transit-cabs"), config.getKeys(false))
                assertEquals("stone", config.getString("elevators.tower.style"))
                val loaded = ElevatorsModule(f.logger, f.plugin)
                assertEquals("stone", loaded.getElevator("tower")!!.style)
                val cab = loaded.getTransitCabs().single()
                assertEquals("stone", cab.style)
                assertEquals(100.5, cab.cab.location.x)
                assertEquals(90f, cab.cab.location.yaw)
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `floor creation rejects missing or malformed name label separators`() {
        val f = Fixture()
        try {
            val module = ElevatorsModule(f.logger, f.plugin)
            listOf("1", "B", "G", "tower").forEach { module.createElevator(it, "stone") }
            mockConstruction(ElevatorFloor::class.java) { floor, context ->
                val id = context.arguments()[0] as String
                val cab = context.arguments()[1] as ElevatorCab
                `when`(floor.id).thenReturn(id)
                `when`(floor.cab).thenReturn(cab)
                `when`(floor.location).thenReturn(cab.location)
            }.use {
                for (id in listOf("1", "B", "G", "tower", "tower-", "-1", "tower-1-2")) {
                    val failure = assertFailsWith<IllegalArgumentException>("Accepted malformed floor ID: $id") {
                        module.createFloor(id, Location(f.world, .5, 60.0, .5))
                    }
                    assertEquals("Format: <name>-<floor>", failure.message)
                    assertNull(module.getFloor(id))
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `accepted floor IDs stay selectable and unchanged after saving and loading`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                mockConstruction(ElevatorFloor::class.java) { floor, context ->
                    val id = context.arguments()[0] as String
                    val cab = context.arguments()[1] as ElevatorCab
                    `when`(floor.id).thenReturn(id)
                    `when`(floor.cab).thenReturn(cab)
                    `when`(floor.location).thenReturn(cab.location)
                }.use {
                    val module = ElevatorsModule(f.logger, f.plugin)
                    listOf("1", "B", "G", "tower").forEach { module.createElevator(it, "stone") }
                    val ids = listOf("1-2", "B-B", "G-G", "tower-2", "tower-99", "tower-B", "tower-G")
                    ids.forEachIndexed { index, id ->
                        module.createFloor(id, Location(f.world, index * 10.0 + .5, 60.0, .5))
                    }
                    val loaded = ElevatorsModule(f.logger, f.plugin)
                    for (id in ids) {
                        assertEquals(id, loaded.getFloor(id)?.id)
                        val elevator = loaded.getElevator(id.substringBefore('-'))!!
                        assertEquals(id, elevator.getFloor("${elevator.name}-${id.substringAfter('-')}")?.id)
                    }
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    private fun Fixture.floorConstruction() = mockConstruction(ElevatorFloor::class.java) { floor, context ->
        val id = context.arguments()[0] as String
        val cab = context.arguments()[1] as ElevatorCab
        `when`(floor.id).thenReturn(id)
        `when`(floor.cab).thenReturn(cab)
        `when`(floor.location).thenReturn(cab.location)
        `when`(floor.elevator).thenReturn(context.arguments()[2] as Elevator)
    }

    @Test fun `floor creation rejects floor 0 and further basements and stores aliases canonically`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                f.floorConstruction().use {
                    val module = ElevatorsModule(f.logger, f.plugin)
                    module.createElevator("tower", "stone")
                    for (id in listOf("tower-0", "tower-B0", "tower-1B", "tower-B2", "tower-B9", "tower-B10", "tower-01", "tower-100")) {
                        assertFailsWith<IllegalArgumentException>("Accepted $id") { module.createFloor(id, Location(f.world, .5, 60.0, .5)) }
                    }
                    assertEquals("tower-G", module.createFloor("tower-1", Location(f.world, .5, 60.0, .5)).id)
                    assertEquals("tower-B", module.createFloor("tower-B1", Location(f.world, 10.5, 60.0, .5)).id)
                    assertFailsWith<IllegalArgumentException> { module.createFloor("tower-G", Location(f.world, 20.5, 60.0, .5)) }
                    assertEquals("tower-G", module.getFloor("tower-1")?.id)
                    assertEquals("tower-B", module.getFloor("tower-B1")?.id)
                    val saved = YamlConfiguration.loadConfiguration(f.directory.resolve("elevators.yml"))
                    assertEquals(setOf("G", "B"), saved.getConfigurationSection("elevators.tower.floors")!!.getKeys(false))
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `an invalid floor is skipped and blocks saving until a reload succeeds`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                f.floorConstruction().use {
                    ElevatorsModule(f.logger, f.plugin).apply {
                        createElevator("tower", "stone")
                        createFloor("tower-G", Location(f.world, .5, 60.0, .5))
                    }
                    val file = f.directory.resolve("elevators.yml")
                    val good = file.readText()
                    for (label in listOf("01", "B0", "B2", "100")) {
                        file.writeText(good.replace("G:", "'$label':"))
                        val module = ElevatorsModule(f.logger, f.plugin) // Must not throw.
                        assertTrue(module.getElevators().single().getFloors().isEmpty(), label)
                        assertFailsWith<IllegalArgumentException> { module.createElevator("other", "stone") }
                        assertEquals(good.replace("G:", "'$label':"), file.readText(), "Config was overwritten for $label")
                        file.writeText(good)
                        assertEquals("Reloaded 1 elevators and 0 transit cabs", f.reload(module))
                        assertEquals("tower-G", module.getFloor("tower-G")?.id)
                        module.createElevator("other", "stone")
                        module.deleteElevator(module.getElevator("other")!!)
                    }
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `floors saved before the canonical labels keep their names, frames and keypad keys`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                f.floorConstruction().use {
                    // The dev server's bank: ground, first floor and one basement, as the old labels allowed.
                    f.directory.resolve("elevators.yml").writeText(oldBank())
                    val module = ElevatorsModule(f.logger, f.plugin)
                    val bank = module.getElevator("bank")!!
                    assertEquals(listOf("bank-G", "bank-1", "bank-B"), bank.getFloors().map { it.id })
                    assertTrue(bank.isRestricted("bank-1"))
                    // Linked frames store the old IDs; the keypad gives G, 01 and B.
                    for (id in listOf("bank-G", "bank-1", "bank-B")) assertEquals(id, module.getFloor(id)?.id)
                    for ((key, id) in listOf("G" to "bank-G", "1" to "bank-1", "B" to "bank-B")) assertEquals(id, bank.findFloor(key)?.id)
                    assertNull(bank.findFloor("B2"))
                    // Changes are allowed and keep the old names in the file.
                    module.createFloor("bank-2", Location(f.world, 60.5, 60.0, .5))
                    val saved = YamlConfiguration.loadConfiguration(f.directory.resolve("elevators.yml"))
                    assertEquals(setOf("G", "1", "B", "2"), saved.getConfigurationSection("elevators.bank.floors")!!.getKeys(false))
                    assertEquals(listOf("1"), saved.getStringList("elevators.bank.restricted-floors"))
                    // B1 is B, so there is no second basement.
                    assertFailsWith<IllegalArgumentException> { module.createFloor("bank-B1", Location(f.world, 80.5, 60.0, .5)) }
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `a basement saved as B1 becomes B with its frames, restriction and permission`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                f.floorConstruction().use {
                    val file = f.directory.resolve("elevators.yml")
                    file.writeText(oldBank("      B:" to "      B1:", "['1']" to "[B1]"))
                    val module = ElevatorsModule(f.logger, f.plugin)
                    val bank = module.getElevator("bank")!!
                    assertEquals(listOf("bank-G", "bank-1", "bank-B"), bank.getFloors().map { it.id })
                    assertEquals(20.5, bank.getFloor("bank-B")!!.location.x)
                    assertTrue(bank.isRestricted("bank-B"))
                    // Linked frames still store bank-B1.
                    assertSame(bank.getFloor("bank-B"), module.getFloor("bank-B1"))

                    val origin = bank.getFloor("bank-G")!!
                    fun rider(vararg permissions: String) = f.player(origin.location.clone()).also { player ->
                        permissions.forEach { `when`(player.hasPermission(it)).thenReturn(true) }
                    }
                    assertEquals("You do not have access to that floor.", module.select(rider(), origin, "B"))
                    for (id in listOf("bank-B1", "bank-B")) {
                        assertNull(module.select(rider("sneakymisc.elevator.floor.$id"), origin, "B"), id)
                        module.travel.cancelDeparture(origin)
                    }

                    // The next change writes the new name.
                    module.createElevator("other", "stone")
                    val saved = YamlConfiguration.loadConfiguration(file)
                    assertEquals(setOf("G", "1", "B"), saved.getConfigurationSection("elevators.bank.floors")!!.getKeys(false))
                    assertEquals(listOf("B"), saved.getStringList("elevators.bank.restricted-floors"))

                    // Both names in one elevator: the second is skipped, and the restriction still holds.
                    file.writeText(oldBank("      '1':" to "      B1:", "['1']" to "[B]"))
                    val twice = ElevatorsModule(f.logger, f.plugin).getElevator("bank")!!
                    assertEquals(listOf("bank-G", "bank-B"), twice.getFloors().map { it.id })
                    assertTrue(twice.isRestricted("bank-B"))
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    private fun oldBank(vararg edits: Pair<String, String>): String {
        fun location(x: Double) = """
            |        ==: org.bukkit.Location
            |        world_key: minecraft:overworld
            |        x: $x
            |        y: 60.0
            |        z: 0.5
            |        pitch: 0.0
            |        yaw: 90.0""".trimMargin()
        return edits.fold("""
            |version: 2
            |elevators:
            |  bank:
            |    style: bank
            |    floors:
            |      G:
            |${location(.5)}
            |      '1':
            |${location(10.5)}
            |      B:
            |${location(20.5)}
            |    restricted-floors: ['1']
            |  rawb:
            |    style: rawb
            |    floors:
            |      G:
            |${location(30.5)}
            |transit-cabs:
            |  bank1:
            |    style: bank
            |    location:
            |${location(40.5)}
            |  rawb1:
            |    style: rawb
            |    location:
            |${location(50.5)}
            |""".trimMargin()) { text, (from, to) ->
            assertTrue(from in text, from)
            text.replaceFirst(from, to)
        }
    }

    @Test fun `one bad entry at startup never turns off the other elevators`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                f.floorConstruction().use {
                    data class Case(val text: String, val floors: List<String>, val cabs: List<String>)
                    val allCabs = listOf("bank1", "rawb1")
                    val cases = listOf(
                        // A bad floor goes alone.
                        Case(oldBank("      B:" to "      B0:"), listOf("bank-G", "bank-1", "rawb-G"), allCabs),
                        Case(oldBank("x: 10.5" to "x: 0.5"), listOf("bank-G", "bank-B", "rawb-G"), allCabs),
                        // A broken elevator, or one whose restrictions are unclear, goes as a whole.
                        Case(oldBank("    style: bank\n" to "    style: [bank]\n"), listOf("rawb-G"), allCabs),
                        Case(oldBank("['1']" to "'1'"), listOf("rawb-G"), allCabs),
                        Case(oldBank("['1']" to "['7']"), listOf("rawb-G"), allCabs),
                        // A bad transit cab goes alone.
                        Case(oldBank("  bank1:" to "  bank-1:"), listOf("bank-G", "bank-1", "bank-B", "rawb-G"), listOf("rawb1")),
                    )
                    for ((text, floors, cabs) in cases) {
                        val file = f.directory.resolve("elevators.yml")
                        file.writeText(text)
                        val module = ElevatorsModule(f.logger, f.plugin)
                        assertEquals(floors, module.getElevators().flatMap { it.getFloors() }.map { it.id }, text)
                        assertEquals(cabs, module.getTransitCabs().map { it.name }, text)
                        // Saving would drop the skipped entry from the file.
                        assertFailsWith<IllegalArgumentException> { module.createElevator("other", "stone") }
                        assertEquals(text, file.readText())
                    }
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `failed reload keeps running elevators and blocks saving`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                f.floorConstruction().use { floors ->
                    val module = ElevatorsModule(f.logger, f.plugin)
                    module.createElevator("tower", "stone")
                    module.createFloor("tower-G", Location(f.world, .5, 60.0, .5))
                    val file = f.directory.resolve("elevators.yml")
                    val broken = file.readText().replace("G:", "B0:")
                    file.writeText(broken)
                    assertTrue(f.reload(module).startsWith("Reload failed: Invalid floor tower-B0"))
                    assertEquals("tower-G", module.getFloor("tower-G")?.id)
                    verify(floors.constructed().first(), never()).cleanup()
                    assertFailsWith<IllegalArgumentException> { module.createElevator("other", "stone") }
                    assertEquals(broken, file.readText())
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `wrong config types are rejected instead of read as empty and keep setup and restrictions`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                bukkit.`when`<World> { Bukkit.getWorld("world") }.thenReturn(f.world)
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                f.floorConstruction().use { floors ->
                    val module = ElevatorsModule(f.logger, f.plugin)
                    module.createElevator("tower", "stone")
                    module.setRestricted(module.createFloor("tower-G", Location(f.world, .5, 60.0, .5)), true)
                    module.createFloor("tower-2", Location(f.world, 10.5, 60.0, .5))
                    module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                    val file = f.directory.resolve("elevators.yml")
                    val good = file.readText()
                    val edits: List<Pair<String, (Fixture) -> Unit>> = listOf(
                        // Restrictions are removed too, so only the floors type check can reject these.
                        "floors as a list (review repro)" to { it.editConfig("elevators.tower.restricted-floors", null); it.editConfig("elevators.tower.floors", listOf("G")) },
                        "floors as text" to { it.editConfig("elevators.tower.restricted-floors", null); it.editConfig("elevators.tower.floors", "G") },
                        "restricted-floors as text" to { it.editConfig("elevators.tower.restricted-floors", "G") },
                        "restricted-floors as a section" to { it.editConfig("elevators.tower.restricted-floors", mapOf("G" to true)) },
                        "restricted-floors entry not a label" to { it.editConfig("elevators.tower.restricted-floors", listOf(listOf("G"))) },
                        "restricted floor missing" to { it.editConfig("elevators.tower.restricted-floors", listOf("5")) },
                        "elevators as a list" to { it.editConfig("elevators", listOf("tower")) },
                        "elevator as text" to { it.editConfig("elevators.tower", "stone") },
                        "style as a list" to { it.editConfig("elevators.tower.style", listOf("stone")) },
                        "transit-cabs as text" to { it.editConfig("transit-cabs", "stone1") },
                        "transit cab as a list" to { it.editConfig("transit-cabs.stone1", listOf("stone")) },
                        "version as text" to { it.editConfig("version", "2") },
                        "invalid YAML" to { _ -> file.writeText("version: 2\nelevators: [unclosed\n") },
                    )
                    for ((case, edit) in edits) {
                        val ground = module.getFloor("tower-G")!!
                        val second = module.getFloor("tower-2")!!
                        edit(f)
                        val edited = file.readText()
                        assertTrue(f.reload(module).startsWith("Reload failed: "), case)
                        // The running setup, including the restriction, is untouched.
                        assertSame(ground, module.getFloor("tower-G"), case)
                        assertSame(second, module.getFloor("tower-2"), case)
                        assertTrue(module.getElevator("tower")!!.isRestricted("tower-G"), case)
                        assertEquals(1, module.getTransitCabs().size, case)
                        verify(ground, never()).cleanup()
                        verify(second, never()).cleanup()
                        // Edits stay blocked and the hand-edited file is not overwritten.
                        assertFailsWith<IllegalArgumentException>(case) { module.setRestricted(ground, false) }
                        assertFailsWith<IllegalArgumentException>(case) { module.createElevator("other", "stone") }
                        assertEquals(edited, file.readText(), case)
                        // Restoring the file recovers.
                        file.writeText(good)
                        assertEquals("Reloaded 1 elevators and 1 transit cabs", f.reload(module), case)
                        verify(ground).cleanup()
                        assertTrue(module.getElevator("tower")!!.isRestricted("tower-G"), case)
                        assertNotNull(module.getFloor("tower-2"), case)
                    }
                    module.createElevator("other", "stone")
                    // Absent optional sections are still fine.
                    file.writeText("version: 2\nelevators:\n  tower:\n    style: stone\n")
                    assertEquals("Reloaded 1 elevators and 0 transit cabs", f.reload(module))
                    assertTrue(module.getElevator("tower")!!.getFloors().isEmpty())
                    assertTrue(floors.constructed().isNotEmpty())
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `reload reads the file off the server thread and applies it on the server thread`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                f.floorConstruction().use {
                    val module = ElevatorsModule(f.logger, f.plugin)
                    module.createElevator("tower", "stone")
                    val file = f.directory.resolve("elevators.yml")
                    val results = mutableListOf<String>()
                    module.reload { results.add(it) }
                    // Nothing is read or applied on the calling thread.
                    assertEquals(1, f.asyncTasks.size)
                    assertTrue(f.mainTasks.isEmpty())
                    // Overlapping reloads and edits are refused while the read is pending.
                    assertFailsWith<IllegalArgumentException> { module.reload { results.add(it) } }
                    assertFailsWith<IllegalArgumentException> { module.createElevator("other", "stone") }
                    // The file is read by the async task, not before it.
                    f.editConfig("elevators.tower.style", "brick")
                    f.asyncTasks.removeAt(0).run()
                    assertEquals("stone", module.getElevator("tower")!!.style)
                    assertTrue(results.isEmpty())
                    f.mainTasks.removeAt(0).run()
                    assertEquals(listOf("Reloaded 1 elevators and 0 transit cabs"), results)
                    assertEquals("brick", module.getElevator("tower")!!.style)
                    module.createElevator("other", "stone")
                    // A missing file on reload is a failure, not an empty setup.
                    file.delete()
                    assertTrue(f.reload(module).startsWith("Reload failed: elevators.yml not found"))
                    assertNotNull(module.getElevator("tower"))
                    assertFailsWith<IllegalArgumentException> { module.createElevator("third", "stone") }
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `reload is cancelled without changes if travel starts during the read`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                val module = ElevatorsModule(f.logger, f.plugin)
                module.createElevator("tower", "stone")
                module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                val origin = f.floor(module, "G", .5)
                f.floor(module, "2", 20.5)
                val passenger = f.player(origin.location.clone())
                val results = mutableListOf<String>()
                module.reload { results.add(it) }
                f.asyncTasks.removeAt(0).run()
                assertNull(module.select(passenger, origin, "2"))
                assertTrue(module.travel.isDeparting(origin))
                f.mainTasks.removeAt(0).run()
                assertTrue(results.single().startsWith("Reload cancelled"))
                assertSame(origin, module.getFloor("tower-G"))
                verify(origin, never()).cleanup()
                // A cancelled reload is not a config error, so edits work again.
                module.createElevator("other", "stone")
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `plugin disable during the read leaves nothing to apply`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                val module = ElevatorsModule(f.logger, f.plugin)
                module.createElevator("tower", "stone")
                val results = mutableListOf<String>()
                module.reload { results.add(it) }
                doThrow(org.bukkit.plugin.IllegalPluginAccessException("disabled"))
                    .`when`(f.scheduler).runTask(eq(f.plugin), any(Runnable::class.java))
                f.asyncTasks.removeAt(0).run() // Must not throw on the async thread.
                assertTrue(results.isEmpty())
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `arrival interrupts only GUI users inside destination before moving current transit occupants`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<org.bukkit.plugin.PluginManager> { Bukkit.getPluginManager() }.thenReturn(f.pluginManager)
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                val module = ElevatorsModule(f.logger, f.plugin)
                module.createElevator("tower", "stone")
                val origin = f.floor(module, "1", .5)
                val destination = f.floor(module, "2", 20.5)
                module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                val incoming = f.player(origin.location.clone())
                val selecting = f.player(destination.location.clone())
                val outside = f.player(Location(f.world, 50.5, 60.0, .5))
                val bystander = f.player(destination.location.clone().add(1.0, 0.0, 0.0))
                var closed: (() -> Unit)? = null
                doAnswer { call -> closed = call.getArgument(0); ElevatorTask {} }.`when`(origin).close(callbackMatcher())
                fun gui(viewer: Player): ElevatorGUI {
                    val gui = mock(ElevatorGUI::class.java)
                    val inventory = mock(Inventory::class.java)
                    `when`(gui.floor).thenReturn(destination)
                    `when`(gui.inventory).thenReturn(inventory)
                    `when`(inventory.viewers).thenReturn(listOf(viewer))
                    module.guis.add(gui)
                    return gui
                }
                val selectedGui = gui(selecting)
                val outsideGui = gui(outside)
                assertEquals(ElevatorDepartureResult.STARTED, module.travel.start(origin, destination))
                verify(f.doors.constructed().last(), times(2)).initialize()
                assertTrue(f.particleTicks.isEmpty())
                closed!!()
                assertEquals(1, f.particleTicks.size)
                f.particleTicks.single().run()
                val transitCount = mockingDetails(f.world).invocations.count { it.method.name == "spawnParticle" }
                assertEquals(100.5, incoming.location.x)
                // A summoned account is discovered at arrival without registration or music.
                val summoned = f.player(incoming.location.clone().add(1.0, 0.0, 0.0))
                // Music starts immediately, attached to the account, with only arrival scheduled.
                verify(incoming).playSound(incoming, "lom:elevator", SoundCategory.MASTER, 1f, 1f)
                f.callbacks.single().run()
                assertEquals(20.5, incoming.location.x)
                assertEquals(21.5, summoned.location.x)
                verify(selectedGui).invalidate()
                verify(outsideGui).invalidate()
                verify(selecting).closeInventory()
                verify(selecting).damage(1.0)
                verify(selecting).playSound(selecting, "minecraft:block.amethyst_block.chime", SoundCategory.MASTER, 1f, 1.5f)
                verify(outside, never()).damage(anyDouble())
                verify(bystander, never()).damage(anyDouble())
                verify(summoned, never()).playSound(summoned, "lom:elevator", SoundCategory.MASTER, 1f, 1f)
                verify(incoming, never()).playSound(any(Location::class.java), eq("lom:elevator"), eq(SoundCategory.MASTER), anyFloat(), anyFloat())
                verify(incoming, never()).stopSound("lom:elevator", SoundCategory.MASTER)
                verify(summoned, never()).stopSound("lom:elevator", SoundCategory.MASTER)
                verify(destination).open()
                verify(f.particleTasks.single()).cancel()
                val emitted = mockingDetails(f.world).invocations.count { it.method.name == "spawnParticle" }
                assertEquals(transitCount + 144, emitted)
                val arrivalParticles = mockingDetails(f.world).invocations.filter { it.method.name == "spawnParticle" }.takeLast(144)
                for (particle in arrivalParticles) {
                    val position = particle.arguments[1] as Location
                    assertParticleBounds(destination.cab, position)
                    assertEquals(Particle.TRAIL, particle.arguments[0])
                    assertEquals(1, particle.arguments[2])
                    assertEquals(listOf(0.0, 0.0, 0.0, 0.0), particle.arguments.slice(3..6))
                    val trail = particle.arguments[7] as Particle.Trail
                    assertParticleBounds(destination.cab, trail.target)
                    assertEquals(4.2 / 3, (position.y - trail.target.y) / trail.duration, .00001) // Same-height travel settles downward.
                    assertEquals(2, trail.duration)
                    assertTrue(trail.color.blue > trail.color.green && trail.color.red > trail.color.green)
                }
                f.particleTicks.single().run() // A stale tick must not emit after arrival.
                assertEquals(emitted, mockingDetails(f.world).invocations.count { it.method.name == "spawnParticle" })
                verify(f.scheduler).runTaskLater(eq(f.plugin), any(Runnable::class.java), eq(2L))
                f.callbacks.last().run()
                val restingParticles = mockingDetails(f.world).invocations.filter { it.method.name == "spawnParticle" }.drop(emitted)
                assertEquals(144, restingParticles.size)
                for ((arrival, resting) in arrivalParticles.zip(restingParticles)) {
                    assertEquals((arrival.arguments[7] as Particle.Trail).target, resting.arguments[1])
                    assertEquals(Particle.DUST, resting.arguments[0])
                    assertEquals(listOf(0.0, 0.0, 0.0, 0.0), resting.arguments.slice(3..6))
                    assertEquals((arrival.arguments[7] as Particle.Trail).color, (resting.arguments[7] as Particle.DustOptions).color)
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `restricted floors need the selector's permission and persist`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                val module = ElevatorsModule(f.logger, f.plugin)
                module.createElevator("tower", "stone")
                val origin = f.floor(module, "1", .5)
                val vip = f.floor(module, "2", 20.5)
                module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                module.setRestricted(vip, true)
                val guest = f.player(origin.location.clone())
                val allowed = f.player(origin.location.clone())
                `when`(allowed.hasPermission("sneakymisc.elevator.floor.tower-2")).thenReturn(true)
                assertEquals("You do not have access to that floor.", module.select(guest, origin, "2"))
                assertNull(module.select(allowed, origin, "2"))
                assertTrue(module.travel.isDeparting(origin))
                val saved = YamlConfiguration.loadConfiguration(f.directory.resolve("elevators.yml"))
                assertEquals(listOf("2"), saved.getStringList("elevators.tower.restricted-floors"))
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `transit doors initialize on creation and reload and are removed on deletion`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                val module = ElevatorsModule(f.logger, f.plugin)
                module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                val created = f.doors.constructed().single()
                verify(created).initialize()
                val loaded = ElevatorsModule(f.logger, f.plugin)
                verify(f.doors.constructed().last()).initialize()
                loaded.deleteTransitCab("stone1")
                verify(f.doors.constructed().last()).cleanup()
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `transit keypad uses the keypad model and only the main hand click tries to start travel`() {
        val f = Fixture()
        try {
            val module = ElevatorsModule(f.logger, f.plugin)
            module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
            val frame = mock(ItemFrame::class.java)
            val pdc = mock(PersistentDataContainer::class.java)
            `when`(frame.location).thenReturn(Location(f.world, 102.96875, -38.5, .5))
            `when`(frame.persistentDataContainer).thenReturn(pdc)
            mockConstruction(ItemStack::class.java) { item, _ ->
                `when`(item.itemMeta).thenReturn(mock(ItemMeta::class.java, RETURNS_DEEP_STUBS))
            }.use {
                module.linkTransitKeypad(frame, "stone1")
                verify(frame).setVisible(false)
                verify(frame).setItem(any(ItemStack::class.java))
                verify(pdc).remove(ElevatorsModule.CONTROL_FLOOR)
                verify(pdc).remove(ElevatorsModule.CONTROL_MODE)
                verify(pdc).set(ElevatorsModule.TRANSIT_KEYPAD, PersistentDataType.STRING, "stone1")
            }
            `when`(pdc.has(ElevatorsModule.TRANSIT_KEYPAD, PersistentDataType.STRING)).thenReturn(true)
            `when`(pdc.get(ElevatorsModule.TRANSIT_KEYPAD, PersistentDataType.STRING)).thenReturn("stone1")
            val player = f.player(Location(f.world, 100.5, -40.0, .5))
            for (hand in org.bukkit.inventory.EquipmentSlot.entries.filter { it == org.bukkit.inventory.EquipmentSlot.HAND || it == org.bukkit.inventory.EquipmentSlot.OFF_HAND }) {
                val event = org.bukkit.event.player.PlayerInteractEntityEvent(player, frame, hand)
                module.onFrame(event)
                assertTrue(event.isCancelled)
            }
            verify(player, never()).openInventory(any(Inventory::class.java))
            // No stone elevator floors exist, so the single main-hand attempt fails audibly.
            verify(player, times(1)).playSound(player, "lom:fail_wrong", SoundCategory.MASTER, 1f, 1f)
            verify(frame, times(1)).setItem(any(ItemStack::class.java))
            `when`(frame.location).thenReturn(Location(f.world, 110.5, -38.5, .5))
            assertFailsWith<IllegalArgumentException> { module.linkTransitKeypad(frame, "stone1") }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `transit keypad sends idle cab occupants to an accessible floor of the cab style`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<org.bukkit.plugin.PluginManager> { Bukkit.getPluginManager() }.thenReturn(f.pluginManager)
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                bukkit.`when`<World> { Bukkit.getWorld(NamespacedKey.minecraft("overworld")) }.thenReturn(f.world)
                val module = ElevatorsModule(f.logger, f.plugin)
                module.createElevator("tower", "stone")
                module.createElevator("hut", "wood")
                val restricted = f.floor(module, "G", .5)
                val destination = f.floor(module, "2", 20.5, 80.0)
                module.setRestricted(restricted, true)
                module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                module.createTransitCab("wood1", "wood", Location(f.world, 200.5, -40.0, .5))
                val stone = module.getTransitCabs().single { it.name == "stone1" }
                val wood = module.getTransitCabs().single { it.name == "wood1" }
                val stranded = f.player(stone.cab.location.clone())
                val companion = f.player(stone.cab.location.clone().add(1.0, 0.0, 0.0))
                val outside = f.player(Location(f.world, 50.5, 60.0, .5))
                val woodRider = f.player(wood.cab.location.clone())

                module.startRandomTransit(outside, stone)
                module.startRandomTransit(woodRider, wood) // No wood elevator floors exist.
                for (player in listOf(outside, woodRider)) verify(player).playSound(player, "lom:fail_wrong", SoundCategory.MASTER, 1f, 1f)
                assertTrue(module.travel.isIdle())

                module.startRandomTransit(stranded, stone)
                assertTrue(module.travel.uses(stone))
                assertTrue(module.travel.involves(destination)) // The restricted floor is never picked.
                for (player in listOf(stranded, companion)) verify(player).playSound(player, "lom:elevator", SoundCategory.MASTER, 1f, 1f)
                assertEquals(1, f.particleTicks.size)
                module.startRandomTransit(companion, stone) // Clicks during travel do nothing.
                verify(companion, never()).playSound(companion, "lom:fail_wrong", SoundCategory.MASTER, 1f, 1f)

                f.callbacks.first().run()
                assertEquals(20.5, stranded.location.x)
                assertEquals(80.0, stranded.location.y)
                assertEquals(21.5, companion.location.x)
                verify(destination).open()
                verify(restricted, never()).open()
                assertTrue(module.travel.isIdle())
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `ride music replaces the resource pack sound and stops when elevator travel ends`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<org.bukkit.plugin.PluginManager> { Bukkit.getPluginManager() }.thenReturn(f.pluginManager)
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                val module = ElevatorsModule(f.logger, f.plugin)
                module.createElevator("tower", "stone")
                val origin = f.floor(module, "1", .5)
                val destination = f.floor(module, "2", 20.5, 80.0)
                module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                val transit = module.getTransitCabs().single()
                val started = mutableListOf<ElevatorCab>()
                var stopped = 0
                module.rideMusic = ElevatorMusic { cab, _ -> started.add(cab); ElevatorTask { stopped++ } }
                var closed: (() -> Unit)? = null
                doAnswer { call -> closed = call.getArgument(0); ElevatorTask {} }.`when`(origin).close(callbackMatcher())

                val rider = f.player(origin.location.clone())
                assertEquals(ElevatorDepartureResult.STARTED, module.travel.start(origin, destination))
                assertTrue(started.isEmpty()) // Nothing plays while the doors close.
                closed!!()
                assertEquals(listOf(transit.cab), started)
                assertEquals(0, stopped)
                f.callbacks.last().run()
                assertEquals(20.5, rider.location.x)
                assertEquals(1, stopped)

                // Travel from inside the cab plays it too, and disabling the plugin mid-travel stops it.
                val stranded = f.player(transit.cab.location.clone())
                module.startRandomTransit(stranded, transit)
                assertEquals(listOf(transit.cab, transit.cab), started)
                assertEquals(1, stopped)
                module.onDisable(org.bukkit.event.server.PluginDisableEvent(f.plugin))
                assertEquals(2, stopped)
                for (player in listOf(rider, stranded)) verify(player, never()).playSound(player, "lom:elevator", SoundCategory.MASTER, 1f, 1f)
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `ride music that cannot play falls back to the resource pack sound without failing travel`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                val module = ElevatorsModule(f.logger, f.plugin)
                module.createElevator("tower", "stone")
                f.floor(module, "2", 20.5, 80.0)
                module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                val transit = module.getTransitCabs().single()
                val rider = f.player(transit.cab.location.clone())
                fun sounds() = mockingDetails(rider).invocations.count { it.method.name == "playSound" && it.arguments[1] == "lom:elevator" }
                fun ride() {
                    module.startRandomTransit(rider, transit)
                    assertTrue(module.travel.uses(transit))
                }
                fun arrive() {
                    f.callbacks.last().run()
                    assertTrue(module.travel.isIdle())
                    rider.teleport(transit.cab.location.clone())
                }

                // An installed SneakyBackingTracks without the API fails to link.
                module.rideMusic = ElevatorMusic { _, _ -> throw NoClassDefFoundError("com/sneakybackingtracks/api/PlotMusic") }
                ride()
                assertEquals(1, sounds())
                arrive()

                // A missing audio file is only reported after the music started.
                var failed: (() -> Unit)? = null
                var stopped = 0
                module.rideMusic = ElevatorMusic { _, report -> failed = report; ElevatorTask { stopped++ } }
                ride()
                assertEquals(1, sounds())
                failed!!()
                assertEquals(2, sounds())
                failed() // A repeated report plays nothing more.
                assertEquals(2, sounds())
                arrive()
                assertEquals(0, stopped) // The failed music was already dropped.

                // A report that arrives after the elevator travel ended plays nothing.
                ride()
                arrive()
                assertEquals(1, stopped)
                failed()
                assertEquals(2, sounds())
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `transit cab interior lights are bright during travel and dim afterwards`() {
        val f = Fixture()
        try {
            mockStatic(Bukkit::class.java).use { bukkit ->
                bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                val module = ElevatorsModule(f.logger, f.plugin)
                module.createElevator("tower", "stone")
                val origin = f.floor(module, "1", .5)
                val destination = f.floor(module, "2", 20.5, 80.0)
                module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                val transit = module.getTransitCabs().single()
                // Interior corners at floor and top layer, plus the ceiling and a wall just outside.
                val inside = listOf(f.light(98, -40, -2, 1), f.light(102, -36, 2, 7), f.light(100, -38, 0, 15))
                val ceiling = f.light(100, -35, 0, 3)
                val wall = f.light(103, -38, 0, 3)
                fun assertLevels(level: Int) {
                    inside.forEach { assertEquals(level, it.level) }
                    assertEquals(3, ceiling.level)
                    assertEquals(3, wall.level)
                }

                f.player(origin.location.clone())
                var closed: (() -> Unit)? = null
                doAnswer { call -> closed = call.getArgument(0); ElevatorTask {} }.`when`(origin).close(callbackMatcher())
                assertEquals(ElevatorDepartureResult.STARTED, module.travel.start(origin, destination))
                assertLevels(15)
                verify(f.blocks.getValue(Triple(98, -40, -2))).setBlockData(inside[0], false)
                verify(f.blocks.getValue(Triple(100, -38, 0)), never()).setBlockData(any(), anyBoolean())
                closed!!()
                f.callbacks.last().run()
                assertTrue(module.travel.isIdle())
                assertLevels(1)

                // Travel from inside the cab has no boarding teleport but still lights up.
                val rider = f.player(transit.cab.location.clone())
                module.startRandomTransit(rider, transit)
                assertTrue(module.travel.uses(transit))
                assertLevels(15)
                module.onDisable(org.bukkit.event.server.PluginDisableEvent(f.plugin))
                assertLevels(1)
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `creative and spectator riders get sparkles and arrive like anyone else`() {
        for (mode in listOf(GameMode.CREATIVE, GameMode.SPECTATOR)) {
            val f = Fixture()
            try {
                mockStatic(Bukkit::class.java).use { bukkit ->
                    bukkit.`when`<org.bukkit.plugin.PluginManager> { Bukkit.getPluginManager() }.thenReturn(f.pluginManager)
                    bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                    val module = ElevatorsModule(f.logger, f.plugin)
                    module.createElevator("tower", "stone")
                    val origin = f.floor(module, "1", .5)
                    val destination = f.floor(module, "2", 20.5, 80.0)
                    module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                    val rider = f.player(origin.location.clone())
                    `when`(rider.gameMode).thenReturn(mode)
                    var closed: (() -> Unit)? = null
                    doAnswer { call -> closed = call.getArgument(0); ElevatorTask {} }.`when`(origin).close(callbackMatcher())
                    assertEquals(ElevatorDepartureResult.STARTED, module.travel.start(origin, destination))
                    closed!!()
                    assertEquals(100.5, rider.location.x, "$mode boards")
                    f.particleTicks.single().run()
                    assertTrue(mockingDetails(f.world).invocations.any { it.method.name == "spawnParticle" }, "$mode sees sparkles")
                    f.callbacks.single().run()
                    assertEquals(20.5, rider.location.x, "$mode arrives")
                    verify(destination).open()
                }
            } finally { f.doors.close(); f.directory.deleteRecursively() }
        }
    }

    @Test fun `transit sparkles oppose elevator height direction skip empty cabs and stop on shutdown`() {
        for (destinationY in listOf(40.0, 60.0, 80.0)) {
            val f = Fixture()
            try {
                mockStatic(Bukkit::class.java).use { bukkit ->
                    bukkit.`when`<org.bukkit.plugin.PluginManager> { Bukkit.getPluginManager() }.thenReturn(f.pluginManager)
                    bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                    val module = ElevatorsModule(f.logger, f.plugin)
                    module.createElevator("tower", "stone")
                    val origin = f.floor(module, "1", .5)
                    val destination = f.floor(module, "2", 20.5, destinationY)
                    module.createTransitCab("stone1", "stone", Location(f.world, 100.5, -40.0, .5))
                    val player = f.player(origin.location.clone())
                    var closed: (() -> Unit)? = null
                    doAnswer { call -> closed = call.getArgument(0); ElevatorTask {} }.`when`(origin).close(callbackMatcher())
                    assertEquals(ElevatorDepartureResult.STARTED, module.travel.start(origin, destination))
                    closed!!()
                    f.particleTicks.single().run()
                    val particles = mockingDetails(f.world).invocations.filter { it.method.name == "spawnParticle" }
                    assertTrue(particles.size in 1..3)
                    val emitted = particles.size
                    for (particle in particles) {
                        val cab = module.getTransitCabs().single().cab
                        val position = particle.arguments[1] as Location
                        assertParticleBounds(cab, position)
                        if (destinationY == 60.0) {
                            assertEquals(Particle.DUST, particle.arguments[0])
                        } else {
                            assertEquals(Particle.TRAIL, particle.arguments[0])
                            val trail = particle.arguments[7] as Particle.Trail
                            assertParticleBounds(cab, trail.target)
                            assertEquals(position.x, trail.target.x)
                            assertEquals(position.z, trail.target.z)
                            val travelDirection = destinationY.compareTo(60.0)
                            assertEquals(-travelDirection, trail.target.y.compareTo(position.y))
                            val distance = kotlin.math.abs(trail.target.y - position.y)
                            assertTrue(distance in 1.47..4.2)
                            assertTrue(trail.duration in 45..128)
                            assertEquals(4.2 / 128, distance / trail.duration, .0005)
                            assertTrue(trail.color.blue > trail.color.green && trail.color.red > trail.color.green)
                        }
                        assertEquals(listOf(0.0, 0.0, 0.0, 0.0), particle.arguments.slice(3..6))
                    }
                    player.teleport(origin.location)
                    f.particleTicks.single().run()
                    assertEquals(emitted, mockingDetails(f.world).invocations.count { it.method.name == "spawnParticle" })
                    module.onDisable(org.bukkit.event.server.PluginDisableEvent(f.plugin))
                    verify(f.particleTasks.single()).cancel()
                    player.teleport(module.getTransitCabs().single().cab.location)
                    f.particleTicks.single().run()
                    assertEquals(emitted, mockingDetails(f.world).invocations.count { it.method.name == "spawnParticle" })
                }
            } finally { f.doors.close(); f.directory.deleteRecursively() }
        }
    }

    @Test fun `transit trails accelerate over the ride within the cab interior`() {
        for (movementY in listOf(-1.0, 1.0)) {
            val f = Fixture()
            try {
                mockStatic(Bukkit::class.java).use { bukkit ->
                    bukkit.`when`<org.bukkit.plugin.PluginManager> { Bukkit.getPluginManager() }.thenReturn(f.pluginManager)
                    bukkit.`when`<BukkitScheduler> { Bukkit.getScheduler() }.thenReturn(f.scheduler)
                    val cab = ElevatorCab.at(Location(f.world, .5, 60.0, .5))
                    f.player(cab.location.clone())
                    val effects = ElevatorParticles(f.plugin, cab, movementY, 330L)
                    effects.start()
                    val speeds = mutableListOf<Double>()
                    val counts = mutableListOf<Int>()
                    val startingHeights = mutableSetOf<Double>()
                    repeat(331) {
                        val before = mockingDetails(f.world).invocations.count { it.method.name == "spawnParticle" }
                        f.particleTicks.single().run()
                        val frame = mockingDetails(f.world).invocations.filter { it.method.name == "spawnParticle" }.drop(before)
                        counts.add(frame.size)
                        val frameSpeeds = frame.map { particle ->
                            val start = particle.arguments[1] as Location
                            val trail = particle.arguments[7] as Particle.Trail
                            assertParticleBounds(cab, start)
                            assertParticleBounds(cab, trail.target)
                            assertEquals(movementY.toInt(), trail.target.y.compareTo(start.y))
                            startingHeights.add(start.y)
                            kotlin.math.abs(trail.target.y - start.y) / trail.duration
                        }
                        speeds.add(frameSpeeds.average())
                    }
                    assertTrue(counts.first() in 1..3)
                    assertTrue(counts.last() in 36..60)
                    assertTrue(counts.takeLast(30).sum() > counts.take(30).sum() * 10)
                    assertTrue(speeds.first() < .034) // At least four times slower than the old opening drift.
                    assertTrue(speeds.last() > 1.0)
                    assertTrue(speeds[165] > speeds.first() * 5)
                    assertTrue(speeds.last() - speeds[165] > speeds[165] - speeds.first())
                    assertTrue(startingHeights.size > 100) // Spawn phases must not form uniform horizontal sheets.
                    verify(f.scheduler).runTaskTimer(eq(f.plugin), any(Runnable::class.java), eq(0L), eq(1L))
                    effects.stop()
                }
            } finally { f.doors.close(); f.directory.deleteRecursively() }
        }
    }

    private fun assertParticleBounds(cab: ElevatorCab, position: Location) {
        assertEquals(cab.location.world, position.world)
        val offset = position.toVector().subtract(cab.location.toVector())
        assertTrue(offset.x in -2.5..2.5 && offset.z in -2.5..2.5)
        assertTrue(offset.y >= 0.0 && offset.y < 5.0)
    }

    private fun callbackMatcher(): () -> Unit {
        any<() -> Unit>()
        // A real function avoids passing null through Kotlin's parameter check at this seam.
        return {}
    }

    @Test fun `frames just inside every cab wall become keypads when linked`() {
        val f = Fixture()
        try {
            val module = ElevatorsModule(f.logger, f.plugin)
            val floor = ElevatorFloor("tower-1", ElevatorCab.at(Location(f.world, .5, 60.0, .5)), Elevator("tower", "stone"))
            mockConstruction(ItemStack::class.java) { item, _ ->
                `when`(item.itemMeta).thenReturn(mock(ItemMeta::class.java, RETURNS_DEEP_STUBS))
            }.use {
                val positions = listOf(
                    Location(f.world, -1.96875, 61.5, .5),
                    Location(f.world, 2.96875, 61.5, .5),
                    Location(f.world, .5, 61.5, -1.96875),
                    Location(f.world, .5, 61.5, 2.96875),
                )
                for (position in positions) {
                    val frame = mock(ItemFrame::class.java)
                    val pdc = mock(PersistentDataContainer::class.java)
                    `when`(frame.location).thenReturn(position)
                    `when`(frame.persistentDataContainer).thenReturn(pdc)
                    assertEquals("keypad", module.link(frame, floor))
                    verify(pdc).set(ElevatorsModule.CONTROL_FLOOR, PersistentDataType.STRING, "tower-1")
                    verify(pdc).set(ElevatorsModule.CONTROL_MODE, PersistentDataType.STRING, "select")
                    verify(frame).setItem(any(ItemStack::class.java))
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `loading migrates legacy keypad items to the panel model and leaves other frames alone`() {
        val f = Fixture()
        try {
            val module = ElevatorsModule(f.logger, f.plugin)
            fun item(model: NamespacedKey?, strings: List<String>): ItemStack {
                val meta = mock(ItemMeta::class.java, RETURNS_DEEP_STUBS)
                `when`(meta.itemModel).thenReturn(model)
                `when`(meta.customModelDataComponent.strings).thenReturn(strings)
                return mock(ItemStack::class.java).also {
                    `when`(it.hasItemMeta()).thenReturn(true)
                    `when`(it.itemMeta).thenReturn(meta)
                }
            }
            fun frame(item: ItemStack?, mode: String? = null, transit: Boolean = false): ItemFrame {
                val frame = mock(ItemFrame::class.java)
                val pdc = mock(PersistentDataContainer::class.java)
                `when`(frame.persistentDataContainer).thenReturn(pdc)
                `when`(frame.item).thenReturn(item)
                `when`(pdc.get(ElevatorsModule.CONTROL_MODE, PersistentDataType.STRING)).thenReturn(mode)
                `when`(pdc.has(ElevatorsModule.TRANSIT_KEYPAD, PersistentDataType.STRING)).thenReturn(transit)
                return frame
            }
            val panelModel = NamespacedKey("lom", "elevator_gui")
            val legacy = item(null, emptyList())
            mockConstruction(ItemStack::class.java) { constructed, _ ->
                `when`(constructed.itemMeta).thenReturn(mock(ItemMeta::class.java, RETURNS_DEEP_STUBS))
            }.use {
                for (changed in listOf(frame(legacy, mode = "select"), frame(legacy, transit = true), frame(null, mode = "select"),
                    frame(item(panelModel, listOf("gui")), mode = "select"))) {
                    assertTrue(module.migrateKeypad(changed))
                    verify(changed).setItem(any(ItemStack::class.java), eq(false))
                }
                for (kept in listOf(frame(item(panelModel, listOf("panel")), mode = "select"), frame(legacy, mode = "call"), frame(legacy))) {
                    assertFalse(module.migrateKeypad(kept))
                    verify(kept, never()).setItem(any(), anyBoolean())
                }
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `players cannot punch, shoot or break linked frames off the wall but elevator admins can`() {
        val f = Fixture()
        try {
            val module = ElevatorsModule(f.logger, f.plugin)
            fun frame(floor: String? = null, transit: String? = null): ItemFrame {
                val frame = mock(ItemFrame::class.java)
                val pdc = mock(PersistentDataContainer::class.java)
                `when`(frame.persistentDataContainer).thenReturn(pdc)
                `when`(pdc.has(ElevatorsModule.CONTROL_FLOOR, PersistentDataType.STRING)).thenReturn(floor != null)
                `when`(pdc.has(ElevatorsModule.TRANSIT_KEYPAD, PersistentDataType.STRING)).thenReturn(transit != null)
                return frame
            }
            val player = mock(Player::class.java)
            val admin = mock(Player::class.java).also { `when`(it.hasPermission("sneakymisc.elevatorfloor")).thenReturn(true) }
            fun punched(frame: ItemFrame, by: org.bukkit.entity.Entity) = mock(org.bukkit.event.entity.EntityDamageByEntityEvent::class.java).also {
                `when`(it.entity).thenReturn(frame); `when`(it.damager).thenReturn(by); module.onFrameDamage(it)
            }
            fun broken(frame: ItemFrame, by: org.bukkit.entity.Entity) = mock(org.bukkit.event.hanging.HangingBreakByEntityEvent::class.java).also {
                `when`(it.entity).thenReturn(frame); `when`(it.remover).thenReturn(by); module.onFrameBreak(it)
            }
            for (linked in listOf(frame(floor = "tower-1"), frame(transit = "metro"))) {
                verify(punched(linked, player)).isCancelled = true
                verify(broken(linked, player)).isCancelled = true
                verify(punched(linked, mock(org.bukkit.entity.Arrow::class.java))).isCancelled = true
                val exploded = mock(org.bukkit.event.hanging.HangingBreakEvent::class.java).also { `when`(it.entity).thenReturn(linked) }
                module.onFrameBreak(exploded)
                verify(exploded).isCancelled = true
                verify(punched(linked, admin), never()).isCancelled = anyBoolean()
                verify(broken(linked, admin), never()).isCancelled = anyBoolean()
            }
            val plain = frame()
            verify(punched(plain, player), never()).isCancelled = anyBoolean()
            verify(broken(plain, player), never()).isCancelled = anyBoolean()
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `loading marks every linked frame for SneakyPlots and unmarks frames that are no longer linked`() {
        val f = Fixture()
        try {
            val module = ElevatorsModule(f.logger, f.plugin)
            fun data(linkedBy: NamespacedKey?, mark: String?) = mock(PersistentDataContainer::class.java).also { pdc ->
                if (linkedBy != null) `when`(pdc.has(linkedBy, PersistentDataType.STRING)).thenReturn(true)
                `when`(pdc.get(ElevatorsModule.PLOTS_THING, PersistentDataType.STRING)).thenReturn(mark)
                module.markControl(mock(ItemFrame::class.java).also { `when`(it.persistentDataContainer).thenReturn(pdc) })
            }
            val thing = "sneakymisc:elevator"
            for (link in listOf(ElevatorsModule.CONTROL_FLOOR, ElevatorsModule.TRANSIT_KEYPAD)) {
                verify(data(link, null)).set(ElevatorsModule.PLOTS_THING, PersistentDataType.STRING, thing)
                verify(data(link, thing), never()).set(ElevatorsModule.PLOTS_THING, PersistentDataType.STRING, thing)
            }
            verify(data(null, thing)).remove(ElevatorsModule.PLOTS_THING)
            for (mark in listOf(null, "sneakypaintings:canvas")) verify(data(null, mark), never()).remove(ElevatorsModule.PLOTS_THING)
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `SneakyPlots learns which buttons call an elevator and an older one changes nothing`() {
        val f = Fixture()
        try {
            val services = mock(org.bukkit.plugin.ServicesManager::class.java)
            val plots = mock(SneakyPlotsApi::class.java)
            `when`(f.plugin.server.servicesManager).thenReturn(services)
            `when`(services.load(SneakyPlotsApi::class.java)).thenReturn(plots)
            `when`(f.pluginManager.isPluginEnabled("SneakyPlots")).thenReturn(true)
            var thingOf: Function<Block, NamespacedKey?>? = null
            doAnswer { thingOf = it.getArgument(1); null }.`when`(plots).nameBlocks(any() ?: f.plugin, any() ?: Function { null })

            val module = ElevatorsModule(f.logger, f.plugin)
            module.createElevator("tower", "stone")
            f.floor(module, "2", 0.5)
            fun frame(mode: String, floor: String) = mock(ItemFrame::class.java).also { frame ->
                val pdc = mock(PersistentDataContainer::class.java)
                `when`(frame.persistentDataContainer).thenReturn(pdc)
                `when`(pdc.get(ElevatorsModule.CONTROL_MODE, PersistentDataType.STRING)).thenReturn(mode)
                `when`(pdc.get(ElevatorsModule.CONTROL_FLOOR, PersistentDataType.STRING)).thenReturn(floor)
            }
            fun thing(type: Material, vararg nearby: ItemFrame): NamespacedKey? {
                val block = mock(Block::class.java)
                val at = Location(f.world, 5.0, 61.0, 0.0)
                `when`(block.type).thenReturn(type)
                `when`(block.world).thenReturn(f.world)
                `when`(block.location).thenReturn(at)
                `when`(f.world.getNearbyEntities(at, 1.0, 1.0, 1.0)).thenReturn(nearby.toList())
                return thingOf!!.apply(block)
            }
            // Paper's Tag constants are read from the server once, when the first of them is used.
            mockStatic(Bukkit::class.java) { call ->
                if (call.method.name != "getTag") return@mockStatic null
                val name = call.getArgument<NamespacedKey>(1).key
                mock(Tag::class.java) { asked ->
                    if (asked.method.name == "isTagged") name == "buttons" && (asked.getArgument<Any>(0) as Material).name.endsWith("_BUTTON") else null
                }
            }.use {
                val button = Material.POLISHED_BLACKSTONE_BUTTON
                assertEquals(NamespacedKey("sneakymisc", "elevator"), thing(button, frame("call", "tower-2")))
                assertNull(thing(button))
                assertNull(thing(button, frame("select", "tower-2")))
                assertNull(thing(button, frame("call", "tower-9")), "a deleted floor")
                assertNull(thing(Material.LEVER, frame("call", "tower-2")))
            }

            doThrow(NoSuchMethodError("nameBlocks")).`when`(plots).nameBlocks(any() ?: f.plugin, any() ?: Function { null })
            assertNotNull(ElevatorsModule(f.logger, f.plugin).getElevator("tower"))
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }

    @Test fun `outside frames including other floors and worlds become call controls for the named floor`() {
        val f = Fixture()
        try {
            val module = ElevatorsModule(f.logger, f.plugin)
            val floor = ElevatorFloor("tower-1", ElevatorCab.at(Location(f.world, .5, 60.0, .5)), Elevator("tower", "stone"))
            // Location only weakly references its world, so keep the other world reachable for the whole test.
            val otherWorld = mock(World::class.java)
            val positions = listOf(
                Location(f.world, -2.03125, 61.5, .5),
                Location(f.world, 3.03125, 61.5, .5),
                Location(f.world, .5, 61.5, -2.03125),
                Location(f.world, .5, 61.5, 3.03125),
                Location(f.world, .5, 65.5, .5),
                Location(otherWorld, .5, 61.5, .5),
            )
            for (position in positions) {
                val frame = mock(ItemFrame::class.java)
                val pdc = mock(PersistentDataContainer::class.java)
                `when`(frame.location).thenReturn(position)
                `when`(frame.persistentDataContainer).thenReturn(pdc)
                assertEquals("call control", module.link(frame, floor))
                verify(pdc).set(ElevatorsModule.CONTROL_FLOOR, PersistentDataType.STRING, "tower-1")
                verify(pdc).set(ElevatorsModule.CONTROL_MODE, PersistentDataType.STRING, "call")
                verify(pdc).set(ElevatorsModule.PLOTS_THING, PersistentDataType.STRING, "sneakymisc:elevator")
                verify(frame).setItem(null)
            }
        } finally { f.doors.close(); f.directory.deleteRecursively() }
    }
}
