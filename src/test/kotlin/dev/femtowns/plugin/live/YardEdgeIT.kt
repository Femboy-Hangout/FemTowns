package dev.femtowns.plugin.live

import kotlin.test.Test
import kotlin.test.assertEquals

/** Everything that could get out of a yard, or change the rest of the town. */
class YardEdgeIT {
    private val s by lazy { TownScenes() }
    private lateinit var camp: TownScenes.Place
    private lateinit var staff: FakePlayerClient
    private lateinit var founder: FakePlayerClient
    private val floor = TownScenes.FLOOR
    private val problems = ArrayList<String>()

    private fun at(dx: Int, dz: Int, y: Int = floor) = s.block(camp.x + dx, y, camp.z + dz).removePrefix("minecraft:")

    private fun set(dx: Int, dz: Int, block: String, y: Int = floor) = s.setBlock(camp.x + dx, y, camp.z + dz, block)

    private fun fill(x: IntRange, y: IntRange, z: IntRange, block: String) =
        s.run("execute in minecraft:overworld run fill ${camp.x + x.first} ${y.first} ${camp.z + z.first} ${camp.x + x.last} ${y.last} ${camp.z + z.last} minecraft:$block", 250)

    /** Whether there's any [what] there. Takes it away too. */
    private fun has(x: IntRange, y: IntRange, z: IntRange, what: String): Boolean =
        "success" in s.ask(staff, "execute in minecraft:overworld run fill ${camp.x + x.first} ${y.first} ${camp.z + z.first} ${camp.x + x.last} ${y.last} ${camp.z + z.last} minecraft:air replace $what", "commands.fill")

    private fun check(what: String, wanted: Any, got: Any) {
        println("${if (wanted == got) "PASS" else "FAIL"} $what${if (wanted == got) "" else ": $got, not $wanted"}")
        if (wanted != got) problems += "$what: $got, not $wanted"
    }

    private fun hold(item: String) { s.run("clear Founder"); s.run("give Founder $item", 500); founder.selectHotbarSlot(0) }

    @Test
    fun `nothing gets over the edge`() {
        s.server.use { server ->
            s.start()
            staff = s.join("Staff"); founder = s.join("Founder")
            try {
                s.makeStaff("Staff")
                s.run("lp user Staff permission set minecraft.command.* true", 1500)
                camp = s.camp(staff, 520, 520)
                s.buy(founder, camp, "Elm")
                s.grow(founder, "Elm")
                staff.sendCommand("execute in minecraft:overworld run tp @s ${camp.x + 24} ${floor + 30} ${camp.z + 24}")
                s.run("gamemode spectator Staff")
                // An even, empty strip from inside the yard to 8 blocks outside it.
                fill(14..42, floor..floor + 12, 17..32, "air")
                buckets(); boneMeal(); tree(); sand(); dispensers(); tnt(); tools()
                assertEquals(emptyList(), problems)
            } finally { listOf(staff, founder).forEach { runCatching { it.close() } } }
            Thread.sleep(1000)
            server.stopAndAssertClean()
        }
    }

    /** Looks straight down and uses it. */
    private fun useAtFeet(dx: Int, dz: Int) {
        s.put("Founder", camp.x + dx, camp.z + dz)
        founder.useHeldItem(0f, 90f)
        Thread.sleep(700)
    }

    private fun buckets() {
        for ((item, block) in listOf("water_bucket" to "water", "lava_bucket" to "lava")) for ((dx, wanted) in listOf(24 to block, 15 to "air")) {
            hold(item)
            useAtFeet(dx, 24)
            check("$item at $dx", wanted, at(dx, 24))
            fill(14..42, floor..floor + 1, 17..32, "air")
        }
        for ((dx, wanted) in listOf(24 to "air", 15 to "water")) {
            set(dx, 24, "water")
            hold("bucket")
            useAtFeet(dx, 24)
            // What had run out of it takes a while to dry up.
            Thread.sleep(6000)
            check("an empty bucket at $dx", wanted, at(dx, 24))
            fill(14..42, floor..floor + 1, 17..32, "air")
        }
    }

    private val plants = listOf("#minecraft:flowers", "short_grass", "tall_grass", "firefly_bush", "bush")

    private fun boneMeal() {
        fill(14..42, floor - 1..floor - 1, 17..32, "grass_block")
        // Only this strip: further on are the town's own flowers.
        check("something grows there already", false, plants.map { has(14..32, floor..floor + 1, 17..32, it) }.any { it })
        hold("bone_meal 64")
        s.put("Founder", camp.x + 19, camp.z + 24)
        repeat(12) { founder.useItemOnBlock(camp.x + 17, floor - 1, camp.z + 22 + it % 4); Thread.sleep(250) }
        check("bone meal reached over the edge", false, plants.map { has(14..16, floor..floor + 1, 17..32, it) }.any { it })
        check("bone meal works in the yard", true, plants.map { has(17..32, floor..floor + 1, 17..32, it) }.any { it })
        repeat(5) { founder.useItemOnBlock(camp.x + 16, floor - 1, camp.z + 24); Thread.sleep(250) }
        check("bone meal outside the yard", false, plants.map { has(14..32, floor..floor + 1, 17..32, it) }.any { it })
    }

    private fun tree() {
        set(32, 24, "oak_sapling")
        hold("bone_meal 64")
        s.put("Founder", camp.x + 30, camp.z + 24)
        for (i in 1..40) {
            founder.useItemOnBlock(camp.x + 32, floor, camp.z + 24)
            Thread.sleep(200)
            if (i % 8 == 0 && at(32, 24) == "oak_log") break
        }
        check("a tree at the edge grows", "oak_log", at(32, 24))
        check("its leaves outside the yard", false, has(33..38, floor..floor + 12, 17..32, "#minecraft:leaves"))
        check("its leaves inside", true, has(26..32, floor..floor + 12, 17..32, "#minecraft:leaves"))
        fill(26..38, floor..floor + 12, 17..32, "air")
    }

    /** In the yard it falls. The town's own ground stays put, or a desert would slide away under the houses. */
    private fun sand() {
        for ((dx, wanted) in listOf(24 to "sand", 15 to "air")) {
            set(dx, 24, "sand", floor + 4)
            // A block next to it wakes it up.
            set(dx, 24, "stone", floor + 5)
            Thread.sleep(2500)
            check("sand at $dx on the ground", wanted, at(dx, 24))
            fill(dx..dx, floor..floor + 6, 24..24, "air")
        }
    }

    private fun dispensers() {
        for ((dx, wanted) in listOf(26 to "water", 32 to "air")) {
            set(dx, 24, "dispenser[facing=east]{Items:[{Slot:0b,id:\"minecraft:water_bucket\",count:1}]}")
            set(dx - 1, 24, "redstone_block")
            Thread.sleep(1500)
            check("a dispenser at $dx", wanted, at(dx + 1, 24))
            fill(24..42, floor..floor + 1, 17..32, "air")
        }
    }

    private fun tnt() {
        fill(33..35, floor..floor + 2, 22..26, "dirt")
        s.run("execute in minecraft:overworld run summon minecraft:tnt ${camp.x + 32}.5 $floor ${camp.z + 24}.5 {fuse:5}", 2500)
        check("dirt next to the yard after TNT", "dirt", at(33, 24))
        fill(33..35, floor..floor + 2, 22..26, "air")
    }

    /** An axe, a hoe, a sign and an item frame on what belongs to the town. */
    private fun tools() {
        for ((item, block, after) in listOf(Triple("iron_axe", "oak_log", "stripped_oak_log"), Triple("iron_hoe", "grass_block", "farmland"), Triple("iron_shovel", "grass_block", "dirt_path"))) {
            for (dx in listOf(24, 15)) {
                set(dx, 24, block)
                hold(item)
                s.put("Founder", camp.x + dx, camp.z + 26)
                founder.useItemOnBlock(camp.x + dx, floor, camp.z + 24)
                Thread.sleep(500)
                check("$item at $dx", if (dx == 24) after else block, at(dx, 24))
                set(dx, 24, "air")
            }
        }
        for ((dx, wanted) in listOf(24 to true, 15 to false)) for (item in listOf("item_frame", "armor_stand")) {
            hold(item)
            s.put("Founder", camp.x + dx, camp.z + 26)
            // Not in the same place: an armor stand doesn't fit where a frame hangs.
            val z = if (item == "item_frame") 24 else 29
            founder.useItemOnBlock(camp.x + dx, floor - 1, camp.z + z)
            Thread.sleep(600)
            val found = "pass" in s.ask(staff, "execute in minecraft:overworld if entity @e[type=$item,x=${camp.x + dx},y=$floor,z=${camp.z + z},distance=..2]", "execute.conditional")
            check("$item at $dx", wanted, found)
        }
    }
}
