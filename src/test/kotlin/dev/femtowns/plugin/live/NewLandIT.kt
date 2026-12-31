package dev.femtowns.plugin.live

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertTrue

/** How far apart camps are in a normal world, and whether making new land takes longer with them. Paper only: it measures time. */
class NewLandIT {
    private val root = Path.of("").toAbsolutePath()

    private fun server(jar: Path) = LiveServerHarness("paper", System.getProperty("live.mcVersion"), root, jar, null, normalWorld = true)

    /** Milliseconds for 256 new chunks, at five places. The first place only warms the server up. */
    private fun times(server: LiveServerHarness): List<Long> = (0..5).map { spot ->
        val x = 20_000 + spot * 4000
        val from = server.readLog().length
        val start = System.nanoTime()
        server.sendConsoleCommand("execute in minecraft:overworld run forceload add $x 20000 ${x + 255} 20255")
        val all = (0..15).flatMap { cx -> (0..15).map { cz -> cx to cz } }.joinToString(" ") { (cx, cz) -> "if loaded ${x + cx * 16} 64 ${20000 + cz * 16}" }
        while ("MADE-$spot" !in server.readLog().substring(from)) {
            server.sendConsoleCommand("execute in minecraft:overworld $all run say MADE-$spot")
            Thread.sleep(100)
            check(System.nanoTime() - start < 120_000_000_000) { "New land took over two minutes" }
        }
        ((System.nanoTime() - start) / 1_000_000).also { server.sendConsoleCommand("execute in minecraft:overworld run forceload remove all"); Thread.sleep(1500) }
    }.drop(1)

    @Test
    fun `camps in new land`() {
        assumeTrue(System.getProperty("live.platform") == "paper", "Measured on Paper")
        val with = server(Path.of(System.getProperty("femtowns.jar"))).use { server ->
            server.start()
            val times = times(server)
            val near = (0..15).map { spot ->
                val (x, z) = (spot % 4 * 6000 - 9000) to (spot / 4 * 6000 - 9000)
                val from = server.readLog().length
                server.sendConsoleCommand("execute in minecraft:overworld positioned $x 64 $z run locate structure femtowns:camp")
                val answer = server.awaitLog(Regex("nearest femtowns:camp is at \\[(-?\\d+), ~, (-?\\d+)]"), Duration.ofSeconds(60), from).substring(from)
                val (cx, cz) = Regex("nearest femtowns:camp is at \\[(-?\\d+), ~, (-?\\d+)]").find(answer)!!.destructured
                hypot(cx.toDouble() - x, cz.toDouble() - z).toInt()
            }.sorted()
            println("PASS? nearest camp from 16 places, in blocks: $near, average ${near.average().toInt()}")
            assertTrue(near.average() in 200.0..2500.0, "Camps are too close or too far: $near")
            times
        }
        val plugins = root.resolveSibling("test-server/paper/plugins")
        assumeTrue(Files.isDirectory(plugins), "No test server next to this folder")
        val other = Files.list(plugins).use { files -> files.filter { "LuckPerms-Bukkit" in it.fileName.toString() }.findFirst().orElse(null) }
        assumeTrue(other != null, "No LuckPerms jar")
        // The same land without FemTowns. The harness wants some plugin, so it gets one that has nothing to do with land.
        val without = server(other).use { server -> server.start(); times(server) }
        println("PASS? 256 new chunks with FemTowns: $with ms, without: $without ms")
        // The computer isn't always equally busy, so only a clear difference counts.
        assertTrue(with.sorted()[2] < without.sorted()[2] * 1.4 + 500, "New land is slower with FemTowns: $with, without $without")
    }
}
