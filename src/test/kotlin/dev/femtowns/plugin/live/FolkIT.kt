package dev.femtowns.plugin.live

import kotlin.test.Test
import kotlin.test.assertTrue

/** The three villagers of a camp stay three, also when someone feeds them next to a lot of beds. */
class FolkIT {
    @Test
    fun `they never have children`() {
        val s = TownScenes()
        s.server.use { server ->
            server.start()
            s.join("Staff").use { staff ->
                s.makeStaff("Staff")
                s.run("lp user Staff permission set minecraft.command.* true", 1500)
                val camp = s.camp(staff, 520, 520)
                s.put("Staff", camp.x + 2, camp.z + 6, 11_000)
                fun villagers(where: String) = s.ask(staff, "execute in minecraft:overworld positioned ${camp.x} -60 ${camp.z} if entity @e[type=villager$where]", "execute.conditional")
                assertTrue("pass_count 3" in villagers(",distance=..30"), villagers(",distance=..30"))
                // Two ordinary ones a bit further away get the same. They show that this would really work, so without a child there the test says nothing.
                val x = camp.x + 45
                s.run("execute in minecraft:overworld run fill ${x - 5} -60 ${camp.z - 5} ${x + 5} -59 ${camp.z + 5} minecraft:oak_fence outline")
                // Two layers high is all outline, so the inside is full of fence too.
                s.run("execute in minecraft:overworld run fill ${x - 4} -60 ${camp.z - 4} ${x + 4} -59 ${camp.z + 4} minecraft:air")
                for (dx in listOf(-1, 1)) s.run("execute in minecraft:overworld run summon minecraft:villager ${x + dx} -60 ${camp.z} {FoodLevel:40b}")
                fun bed(bx: Int, bz: Int) { s.setBlock(bx, -60, bz, "red_bed[part=head,facing=north]"); s.setBlock(bx, -60, bz + 1, "red_bed[part=foot,facing=north]") }
                for (i in 0..3) { bed(x - 3 + i * 2, camp.z + 2); bed(x - 3 + i * 2, camp.z - 4); bed(camp.x - 5 + i * 2, camp.z + 10) }
                s.put("Staff", camp.x + 25, camp.z, 2000)
                val end = System.currentTimeMillis() + 300_000
                var ordinary = ""
                // Only once: this restarts what they're doing, and having a child takes them 15 seconds.
                s.run("execute as @e[type=villager] run data modify entity @s FoodLevel set value 40b", 1000)
                while (System.currentTimeMillis() < end && "pass_count 3" !in ordinary) {
                    // In the evening they have time for each other. Before that they look for work for six minutes.
                    s.run("execute in minecraft:overworld run time set 11000")
                    s.run("execute as @e[type=villager] at @s run summon minecraft:item ~ ~ ~ {Item:{id:\"minecraft:bread\",count:16}}", 10_000)
                    ordinary = villagers(",x=$x,distance=..9")
                }
                println("PASS? ordinary villagers with the same food: $ordinary")
                assertTrue(Regex("pass_count ([3-9])").containsMatchIn(ordinary), "The ordinary ones have no child, so this says nothing")
                assertTrue("pass_count 3" in villagers(",distance=..20"), "The camp has children: ${villagers(",distance=..20")}")
                println("PASS camp villagers don't breed")
            }
            Thread.sleep(500)
            server.stopAndAssertClean()
        }
    }
}
