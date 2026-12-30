package dev.femtowns.plugin.live

import org.geysermc.mcprotocollib.protocol.data.game.item.ItemStack
import org.geysermc.mcprotocollib.protocol.data.game.item.component.DataComponentTypes
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The smith, with a real economy and real FemItems gear. Those jars come from the test server; without them it's skipped. */
class SmithIT {
    private lateinit var server: LiveServerHarness
    private lateinit var staff: FakePlayerClient

    private fun run(command: String, waitMs: Long = 400) { server.sendConsoleCommand(command); Thread.sleep(waitMs) }

    private fun ask(command: String, answer: String): String {
        // Too many commands in a row and the server kicks for spam.
        Thread.sleep(600)
        val since = staff.chatCount()
        staff.sendCommand(command)
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            staff.chatSince(since).firstOrNull { Regex(answer).containsMatchIn(it) }?.let { return it }
            Thread.sleep(100)
        }
        throw AssertionError("/$command: no '$answer', only ${staff.chatSince(since)}")
    }

    private fun balance(): Int = Regex("Balance: \\D*([\\d,]+)").find(ask("balance", "Balance: "))!!.groupValues[1].replace(",", "").toInt()

    /** The first hotbar slot as the client knows it: on its own, or below an open menu of three rows. */
    private fun held(): ItemStack {
        Thread.sleep(300)
        return staff.slotUpdatesSince(0).last { if (it.containerId == 0) it.slot == 36 else it.slot == 54 }.item ?: throw AssertionError("Nothing in the hand")
    }

    private fun worn(): Int = held().dataComponentsPatch?.get(DataComponentTypes.DAMAGE) ?: 0

    /** Everything about it except how worn it is. */
    private fun rest(): String = held().let { item ->
        "${item.id} ${item.dataComponentsPatch?.dataComponents.orEmpty().filterKeys { it != DataComponentTypes.DAMAGE }.map { (type, value) -> "$type=$value" }.sorted()}"
    }

    /** Folia has no `/item`. */
    private fun hold(item: String?) {
        run("clear Staff", 200)
        if (item != null) run("give Staff $item")
    }

    /** What he says when there's no question to answer. */
    private fun refuses(answer: String) {
        val screens = staff.openedScreenCount()
        ask("femtowns testsmith", answer)
        assertEquals(screens, staff.openedScreenCount())
    }

    private fun question(command: String = "femtowns testsmith"): OpenedScreen {
        Thread.sleep(600)
        val since = staff.openedScreenCount()
        staff.sendCommand(command)
        return staff.awaitScreenTitleContaining("Smith", since)
    }

    /** Presses yes twice, and gives back what he says. */
    private fun yes(screen: OpenedScreen): String {
        val since = staff.chatCount()
        repeat(2) { staff.clickContainerSlot(screen, 11) }
        staff.awaitChatContaining("Smith:", since)
        Thread.sleep(700)
        return staff.chatSince(since).single { "Smith:" in it }
    }

    private fun costs(price: Int, item: String, command: String = "femtowns testsmith", staysTheSame: Boolean = true) {
        run("eco set Staff 1000")
        hold(item)
        val before = rest()
        assertTrue(worn() > 0, item)
        val said = yes(question(command))
        assertTrue("good as new" in said, "$item: $said")
        assertEquals(1000 - price, balance(), item)
        assertEquals(0, worn(), item)
        if (staysTheSame) assertEquals(before, rest())
    }

    @Test
    fun `repairs what you hold`() {
        val root = Path.of("").toAbsolutePath()
        val folder = root.resolveSibling("test-server")
        fun jar(where: String, name: String): Path? = folder.resolve(where).takeIf(Files::isDirectory)?.let { dir ->
            Files.list(dir).use { files -> files.filter { it.fileName.toString().matches(Regex("(?i)$name-.*\\.jar")) }.findFirst().orElse(null) }
        }
        val jars = listOfNotNull(jar("extra-plugins", "VaultUnlocked"), jar("extra-plugins", "FemEconomy"), jar("paper/plugins", "femitems"),
            jar("paper/plugins", "LuckPerms-Bukkit"))
        val gear = folder.resolve("paper/plugins/FemItems/contents")
        assumeTrue(jars.size == 4 && Files.isDirectory(gear), "No VaultUnlocked, FemEconomy, FemItems and LuckPerms")
        server = LiveServerHarness(
            System.getProperty("live.platform"), System.getProperty("live.mcVersion"), root, Path.of(System.getProperty("femtowns.jar")), null, jars,
            pluginFiles = mapOf("FemItems/contents" to gear),
        )
        server.use {
            server.start()
            FakePlayerClient("Staff", port = server.port).use { player ->
                staff = player
                staff.connectAndAwaitSpawn()
                run("lp user Staff permission set minecraft.command.* true")
                run("lp user Staff permission set femtowns.admin true", 2000)
                assertTrue("FemEconomy" in ask("femtowns", "Money:"))
                nothingToDo()
                paying()
                changing()
                prices()
                customGear()
                hold("iron_sword[damage=100]")
                question()
            }
            Thread.sleep(1500)
            server.stopAndAssertClean()
        }
    }

    private fun nothingToDo() {
        run("clear Staff")
        refuses("Hold what you want")
        hold("dirt")
        refuses("can't do anything with that")
        hold("diamond_sword[unbreakable={},damage=5]")
        refuses("can't do anything with that")
        hold("diamond_sword")
        refuses("nothing wrong with that one")
    }

    private fun paying() {
        // Half worn, a bit over half the price. A double click pays once.
        costs(51, "diamond_pickaxe[damage=781,repair_cost=7,enchantments={\"minecraft:efficiency\":4},custom_name=\"Digger\"]")
        assertTrue("Digger" in rest(), rest())

        run("eco set Staff 50")
        hold("diamond_pickaxe[damage=781]")
        assertTrue("you don't have that much" in yes(question()))
        assertEquals(50, balance())
        assertEquals(781, worn())

        run("eco set Staff 51")
        assertTrue("good as new" in yes(question()))
        assertEquals(0, balance())
    }

    private fun changing() {
        run("eco set Staff 1000")
        // Swapped for something dearer, used a bit more, or put away while the question is open.
        for (other in listOf("netherite_pickaxe[damage=2000]", "iron_pickaxe[damage=101]", null)) {
            hold("iron_pickaxe[damage=100]")
            val open = question()
            hold(other)
            assertTrue("not the same as what you showed me" in yes(open), "$other")
        }
        hold("iron_pickaxe[damage=100]")
        staff.closeContainer(question())
        staff.clickContainerSlot(question(), 15)
        Thread.sleep(800)
        assertEquals(100, worn())
        assertEquals(1000, balance())
    }

    private fun prices() {
        costs(25, "iron_sword[damage=249]")
        costs(100, "elytra[damage=431]")
        costs(250, "netherite_sword[damage=2030]")
        costs(200, "netherite_sword[damage=2030]", "femtowns testsmith market")
        // Only a skin of FemItems on it. FemItems writes the owner on it by itself, so that changes.
        costs(25, "iron_sword[damage=249,custom_data={PublicBukkitValues:{\"femitems:skin\":\"custom:x\"}}]", staysTheSame = false)
    }

    /** Real gear from FemItems. Wearing it out takes `/item`, which only Paper has, so Folia gets items with the same marks. */
    private fun customGear() {
        val mark = "custom_data={PublicBukkitValues:{\"femitems:item\":\"custom:x\"}}"
        costs(400, "leather_chestplate[max_damage=592,damage=591,!repairable,$mark]")
        costs(100, "iron_boots[max_damage=195,damage=194,$mark]")
        if (System.getProperty("live.platform") != "paper") return
        for ((item, price) in listOf("cosmic_sword" to 400, "magmaforged_chestplate" to 400, "platinum_pickaxe" to 400, "molten_mace" to 400,
            "tidecaller_helmet" to 100, "soulpiercer" to 100, "champion_greatsword" to 250)) {
            run("eco set Staff 1000")
            run("clear Staff")
            run("femitems give Staff custom:$item 1", 900)
            run("item modify entity Staff weapon.mainhand {type:\"minecraft:set_damage\",damage:0.001}")
            val before = rest()
            assertTrue(worn() > 0 && "femitems:item" in before, "$item: $before")
            assertTrue("good as new" in yes(question()), item)
            assertEquals(1000 - price, balance(), item)
            assertEquals(0, worn(), item)
            assertEquals(before, rest())
        }
    }
}
