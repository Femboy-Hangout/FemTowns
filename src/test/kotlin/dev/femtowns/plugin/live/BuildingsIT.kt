package dev.femtowns.plugin.live

import dev.femtowns.plugin.buildings.Plot
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Puts every building of a Homestead in a real world, with `/femtowns buildtest`, which checks every block afterwards. */
class BuildingsIT {
    /** The answer, and what was wrong. */
    private fun TownScenes.build(camp: Int, land: String, colour: String): Pair<String, List<String>> {
        // A camp in new land is only really there once someone is near and the land has loaded.
        val from = server.readLog().length
        val deadline = System.currentTimeMillis() + 60_000
        while ("building at" !in console("femtowns buildtest $camp $land $colour", "building at camp $camp|nobody has been at camp $camp")) {
            assertTrue(System.currentTimeMillis() < deadline, "Camp $camp never loaded")
            Thread.sleep(3000)
        }
        val log = server.awaitLog(Regex("buildtest $camp (done|failed)"), Duration.ofSeconds(420), from).substring(from).lines()
        val done = log.first { Regex("buildtest $camp (done|failed)").containsMatchIn(it) }.substringAfter("[FemTowns] ")
        val wrong = log.filter { "buildtest $camp: " in it }.map { it.substringAfter("buildtest ") }
        println("PASS? $done")
        wrong.forEach { println("  FAIL $it") }
        // For GitHub, which shows them with the results.
        val maps = log.filter { "heights $camp " in it }.map { it.substringAfter("heights ") }
        java.io.File("target/heights.txt").appendText("# $done\n" + maps.joinToString("\n") + "\n")
        return done to wrong
    }

    /** Leaves that fall leave saplings, sticks and apples, like after chopping a tree. */
    private fun withoutLeaves(wrong: List<String>) = wrong.filterNot { Regex("dropped (\\w+_sapling|stick|apple)$").containsMatchIn(it) }

    /** On flat land, but one has a hill, a pond and trees in the way. */
    @Test
    fun `every kind of land`() {
        val s = TownScenes(needsLands = false)
        s.server.use { server ->
            server.start()
            val staff = s.join("Staff")
            try {
                s.makeStaff("Staff")
                // Sheep eat the grass, and then it looks like a wrong block.
                s.run("gamerule mob_griefing false")
                val bad = ArrayList<String>()
                for ((number, look) in listOf("plains" to "red", "taiga" to "green", "desert" to "orange", "savanna" to "yellow", "snowy" to "light_blue").withIndex()) {
                    val (land, colour) = look
                    val camp = s.camp(staff, 520 + number * 200, 520)
                    val hilly = land == "plains"
                    if (hilly) {
                        fun fill(x: IntRange, y: IntRange, z: IntRange, block: String) =
                            s.run("execute in minecraft:overworld run fill ${camp.x + x.first} ${y.first} ${camp.z + z.first} ${camp.x + x.last} ${y.last} ${camp.z + z.last} minecraft:$block")
                        // The second house: a hill of seven. The farm: a pond. The well: trees.
                        fill(1..14, -61..-55, 15..31, "stone"); fill(1..14, -54..-54, 15..31, "grass_block")
                        fill(17..29, -63..-61, 3..12, "water")
                        // The first yard is on a hill, and the second one in a hole.
                        fill(17..34, -60..-56, 17..34, "stone"); fill(17..34, -55..-55, 17..34, "grass_block")
                        fill(-32..-20, -62..-61, -32..-20, "air")
                        // A pond up on the slope, that starts right next to the town.
                        fill(32..43, -60..-56, -9..1, "stone"); fill(33..41, -57..-56, -7..-1, "water")
                        // On the way out of the camp: a hill of three to the east, that goes on over the path along the buildings.
                        fill(9..15, -60..-58, -3..3, "dirt"); fill(9..15, -57..-50, -3..3, "air"); fill(9..15, -58..-58, -3..3, "grass_block")
                        for (at in listOf(18 to -10, 24 to -6, 28 to -11)) s.run("execute in minecraft:overworld run place feature minecraft:oak ${camp.x + at.first} -60 ${camp.z + at.second}")
                    }
                    // Someone stands where the first house comes.
                    s.put("Staff", camp.x - 8, camp.z + 23)
                    val before = staff.teleportCount()
                    val (done, wrong) = s.build(camp.number, land, colour)
                    bad += wrong
                    if ("done" !in done) bad += done
                    assertTrue(staff.teleportCount() > before, "They're in the wall of the house")
                    if (hilly) assertTrue("SECOND_HOUSE 0" in done, done)
                    if (hilly) for (yard in listOf(Plot.FIRST_YARD, Plot.SECOND_YARD)) for (x in listOf(yard.area.x.first, yard.area.x.last)) for (z in listOf(yard.area.z.first, yard.area.z.last))
                        assertEquals("minecraft:oak_fence", s.block(camp.x + x, TownScenes.FLOOR, camp.z + z), "No post at $yard $x $z")
                    // The same again, like after a restart: everything's there, so nothing changes.
                    if (hilly) assertTrue("changed=0 " in s.build(camp.number, land, colour).first, "It builds things twice")
                }
                assertEquals(emptyList(), bad)
            } finally { staff.close() }
            server.stopAndAssertClean()
        }
    }

    /** Trees right at the edges of the plots and paths. The game's own ones, and one made by hand so every block of it is known. */
    @Test
    fun `no half trees`() {
        val s = TownScenes(needsLands = false)
        s.server.use { server ->
            server.start()
            val staff = s.join("Staff")
            try {
                s.makeStaff("Staff")
                s.run("gamerule mob_griefing false")
                val camp = s.camp(staff, 520, 520)
                fun set(dx: Int, y: Int, dz: Int, block: String) = s.setBlock(camp.x + dx, TownScenes.FLOOR + y, camp.z + dz, block)
                fun at(dx: Int, y: Int, dz: Int) = s.block(camp.x + dx, TownScenes.FLOOR + y, camp.z + dz).removePrefix("minecraft:")
                val leaf = "oak_leaves[persistent=false,distance=1]"
                // The trunk stands where the first house comes (-13..-2, 16..30), and a branch goes over its west edge.
                for (y in 0..8) set(-12, y, 28, "oak_log")
                for (dx in listOf(-13, -14, -15, -16)) { set(dx, 8, 28, "oak_log[axis=x]"); set(dx, 9, 28, leaf) }
                // A whole tree next to the guard house stays, and so does someone's beam without leaves.
                for (y in 0..5) set(-35, y, 24, "oak_log"); set(-35, 6, 24, leaf); set(-36, 5, 24, leaf)
                set(-37, 6, 12, "oak_log"); set(-37, 7, 12, "oak_leaves[persistent=true]")
                assertEquals(listOf("oak_log", "oak_log", "oak_log"), listOf(at(-15, 8, 28), at(-35, 3, 24), at(-37, 6, 12)), "The trees aren't there")

                val grown = listOf("fancy_oak", "acacia", "dark_oak", "mega_spruce", "cherry").zip(listOf(0 to 32, 15 to 24, 31 to 8, 24 to 0, 31 to -8))
                    .count { (kind, where) ->
                        val from = server.readLog().length
                        s.run("execute in minecraft:overworld run place feature minecraft:$kind ${camp.x + where.first} -60 ${camp.z + where.second}", 1000)
                        "Placed" in server.readLog().substring(from)
                    }
                assertTrue(grown >= 3, "Only $grown of 5 trees grew")

                val (done, wrong) = s.build(camp.number, "plains", "red")
                assertTrue("done" in done, done)
                assertEquals(emptyList(), withoutLeaves(wrong))
                assertEquals(listOf("air", "air"), listOf(at(-15, 8, 28), at(-16, 8, 28)), "Half a tree is left")
                assertEquals(listOf("oak_log", "oak_log", "oak_log", "oak_leaves"), listOf(at(-35, 0, 24), at(-35, 5, 24), at(-37, 6, 12), at(-37, 7, 12)), "It took away what should stay")
                // Its leaves fall like after chopping a tree. Faster here.
                s.run("gamerule random_tick_speed 2000", 6000)
                assertEquals("air", at(-15, 9, 28), "Leaves hang in the air")
                assertEquals("oak_leaves", at(-35, 6, 24), "The whole tree lost its leaves")
                println("PASS no half trees ($grown of the game's own trees)")
            } finally { staff.close() }
            server.stopAndAssertClean()
        }
    }

    /** Pets, villagers, a boat and an item frame where a house comes. */
    @Test
    fun `nobody ends up in a wall`() {
        val s = TownScenes(needsLands = false)
        s.server.use { server ->
            server.start()
            val staff = s.join("Staff")
            try {
                s.makeStaff("Staff")
                s.run("gamerule mob_griefing false")
                s.run("lp user Staff permission set minecraft.command.* true", 1500)
                val camp = s.camp(staff, 520, 520)
                val (x, z) = (camp.x - 8) to (camp.z + 22)
                s.run("execute in minecraft:overworld run fill ${x - 3} -61 ${z - 3} ${x + 3} -61 ${z + 3} minecraft:stone")
                for (summon in listOf("wolf $x.5 -60 $z.5 {Tags:[\"guest\"],NoAI:1b}", "villager ${x + 1}.5 -60 $z.5 {Tags:[\"guest\"],NoAI:1b}", "cat ${x + 2}.5 -60 $z.5 {Tags:[\"guest\"],NoAI:1b,Sitting:1b}",
                    "oak_boat $x.5 -60 ${z + 2}.5 {Tags:[\"guest\"],Passengers:[{id:\"minecraft:pig\",Tags:[\"guest\"],NoAI:1b}]}", "armor_stand ${x - 2}.5 -60 $z.5 {Tags:[\"guest\"]}",
                    "item_frame ${x - 1} -60 ${z - 2} {Facing:1b,Tags:[\"frame\"],Item:{id:\"minecraft:diamond\",count:1}}"))
                    s.run("execute in minecraft:overworld run summon minecraft:$summon", 300)
                fun count(what: String) = s.ask(staff, "execute in minecraft:overworld if entity $what", "execute.conditional")
                assertTrue("pass_count 6" in count("@e[tag=guest]"), "Not everyone is there: ${count("@e[tag=guest]")}")
                assertTrue("pass" in count("@e[tag=frame]"), "No frame")
                val (done, wrong) = s.build(camp.number, "plains", "red")
                assertTrue("done" in done && wrong.none { "dropped" !in it }, "$done $wrong")
                assertTrue("pass_count 6" in count("@e[tag=guest]"), "Someone died: ${count("@e[tag=guest]")}")
                assertTrue("fail" in count("@e[tag=guest,x=${camp.x - 13},y=-64,z=${camp.z + 16},dx=11,dy=20,dz=14]"), "Someone's still where the house is")
                // The frame falls off by itself, and what was in it lies on the ground.
                assertTrue("pass" in count("@e[tag=frame]") || "pass" in count("@e[type=item,nbt={Item:{id:\"minecraft:diamond\"}}]"), "The diamond is gone")
                println("PASS nobody ended up in a wall")
            } finally { staff.close() }
            server.stopAndAssertClean()
        }
    }

    /** The nearest ones, and then one near every kind of land. In two parts, so they can run next to each other. */
    @Test
    fun `in natural land near the start`() = inNaturalLand(listOf(null, null, "forest", "taiga"))

    @Test
    fun `in natural land further away`() = inNaturalLand(listOf("savanna", "desert", "snowy_plains"))

    /** At camps the world made by itself, with its own hills, trees and water. */
    private fun inNaturalLand(biomes: List<String?>) {
        val s = TownScenes(normalWorld = true, needsLands = false)
        s.server.use { server ->
            server.start()
            val staff = s.join("Staff")
            try {
                s.makeStaff("Staff")
                // Sheep eat the grass, and then it looks like a wrong block.
                s.run("gamerule mob_griefing false")
                // Foxes and wolves hunt there. That pets and people are safe is in the test about walls.
                s.run("gamerule mob_drops false")
                // Up to 34,000 blocks for each town, so it goes three times as fast. Folia doesn't have this command.
                if (System.getProperty("live.platform") == "paper") s.console("tick rate 60", "target tick rate")
                val bad = ArrayList<String>()
                s.run("lp user Staff permission set minecraft.command.* true", 1500)
                val lands = HashSet<String>()
                for (biome in biomes) {
                    if (biome != null) {
                        val found = s.console("execute in minecraft:overworld positioned 0 64 0 run locate biome minecraft:$biome", "nearest minecraft:$biome.* is at|Could not find")
                        val (x, z) = checkNotNull(Regex("\\[(-?\\d+), (?:~|-?\\d+), (-?\\d+)]").find(found)) { "No $biome: $found" }.destructured
                        s.run("execute in minecraft:overworld run tp Staff $x 150 $z", 6000)
                    }
                    val chat = staff.chatCount()
                    staff.sendCommand("femtowns findcamp")
                    // By number: `findcamp` also takes you there.
                    val number = Regex("(?i)camp #?(\\d+)").find(s.heard(staff, chat, "(?i)camp #?\\d+", 90))!!.groupValues[1].toInt()
                    Thread.sleep(8000)
                    // The camp near a savanna can stand in something else, so the design goes by the ground there. What the plugin picks by itself is in LandTest.
                    val (x, z) = Regex("#$number at (-?\\d+), (-?\\d+)").find(s.ask(staff, "femtowns camps", "#$number at"))!!.destructured
                    val land = mapOf("desert" to "desert", "savanna" to "savanna", "taiga" to "taiga", "snowy_plains" to "snowy").entries.firstOrNull { (name, _) ->
                        "pass" in s.ask(staff, "execute in minecraft:overworld if biome $x 80 $z minecraft:$name", "execute.conditional")
                    }?.value ?: "plains"
                    lands += land
                    val (done, wrong) = s.build(number, land, "red")
                    println("PASS? near $biome: camp $number at $x $z is $land")
                    bad += withoutLeaves(wrong)
                    if ("done" !in done) bad += done
                }
                assertTrue(lands.size >= 2, "Only $lands")
                assertEquals(emptyList(), bad)
                val steep = server.readLog().lines().filter { "too steep for a town" in it }
                println("PASS no camp at ${steep.size} steep places")
                java.io.File("target/heights.txt").appendText("# ${steep.size} steep places without a camp\n${steep.take(5).joinToString("\n") { it.substringAfter("No camp ") }}\n")
                assertTrue("how steep land is" !in server.readLog(), "It can't see how steep the land is")
            } finally { staff.close() }
            server.stopAndAssertClean()
        }
    }
}
