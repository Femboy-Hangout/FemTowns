package dev.femtowns.plugin.buildings

import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import net.kyori.adventure.text.Component
import org.bukkit.HeightMap
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Tag
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.Container
import org.bukkit.block.Sign
import org.bukkit.block.data.Ageable
import org.bukkit.block.data.BlockData
import org.bukkit.block.data.Rotatable
import org.bukkit.block.data.Waterlogged
import org.bukkit.block.data.type.Farmland
import org.bukkit.block.data.type.Leaves
import org.bukkit.block.data.type.Stairs
import org.bukkit.block.sign.Side
import org.bukkit.block.structure.StructureRotation
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Boat
import org.bukkit.entity.EnderCrystal
import org.bukkit.entity.Enemy
import org.bukkit.entity.Entity
import org.bukkit.entity.FallingBlock
import org.bukkit.entity.Hanging
import org.bukkit.entity.Item
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Minecart
import org.bukkit.entity.TNTPrimed
import org.bukkit.entity.Vehicle
import org.bukkit.entity.WaterMob
import org.bukkit.inventory.BlockInventoryHolder
import org.bukkit.inventory.InventoryHolder
import org.bukkit.loot.Lootable
import org.bukkit.plugin.Plugin
import org.bukkit.util.BoundingBox
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** The kinds of land with their own version of every building. */
enum class Land(val foundation: Material, val steps: Material, val path: Material = Material.DIRT_PATH) {
    PLAINS(Material.COBBLESTONE, Material.COBBLESTONE_STAIRS),
    TAIGA(Material.COBBLESTONE, Material.MOSSY_COBBLESTONE_STAIRS),
    DESERT(Material.SANDSTONE, Material.SANDSTONE_STAIRS, Material.PACKED_MUD),
    SAVANNA(Material.COBBLESTONE, Material.COBBLESTONE_STAIRS),
    SNOWY(Material.COBBLESTONE, Material.STONE_BRICK_STAIRS);

    companion object {
        /** [biome] is its name without `minecraft:`. Camps are only found where the game's villages are, but staff can put one anywhere. */
        fun of(biome: String): Land = when {
            "taiga" in biome && "snowy" !in biome || "grove" in biome && "cherry" !in biome -> TAIGA
            "snowy" in biome || "ice" in biome || "frozen" in biome -> SNOWY
            "desert" in biome || "badlands" in biome || biome == "beach" -> DESERT
            "savanna" in biome -> SAVANNA
            else -> PLAINS
        }
    }
}

/**
 * Puts a building in the world, a few blocks per tick. Everything it needs to know is in [Site], and blocks that are
 * right already are skipped. So after a restart you call [build] again with the same site and it finishes the job.
 */
class BuildingPlacer(private val plugin: Plugin) {
    /** [level] has to be saved before building starts: afterwards the ground can't tell anymore. */
    data class Site(val world: World, val fireX: Int, val fireZ: Int, val plot: Plot, val file: String, val land: Land, val colour: String, val level: Int) {
        val xs get() = fireX + plot.area.x.first..fireX + plot.area.x.last
        val zs get() = fireZ + plot.area.z.first..fireZ + plot.area.z.last
    }

    private class Part(val x: Int, val y: Int, val z: Int, val data: BlockData)
    private class Design(val width: Int, val height: Int, val depth: Int, val parts: List<Part>)

    private val designs = ConcurrentHashMap<String, Design>()

    fun land(world: World, x: Int, y: Int, z: Int): CompletableFuture<Land> {
        val found = CompletableFuture<Land>()
        onLand(world, x..x, z..z, found) { task ->
            task.cancel()
            found.complete(Land.of(world.getBiome(x, y, z).key.key))
        }
        return found
    }

    /** A chest or something else with items in it, where [free] says the ground changes or a building comes. Loot nobody opened yet doesn't count. */
    fun fullChest(world: World, fireX: Int, fireZ: Int, campGround: Int, free: (Int, Int) -> Boolean): CompletableFuture<Location?> {
        val found = CompletableFuture<Location?>()
        val reach = -EDGE..EDGE
        onLand(world, fireX + reach.first..fireX + reach.last, fireZ + reach.first..fireZ + reach.last, found) { task ->
            task.cancel()
            val chunks = ((fireX + reach.first shr 4)..(fireX + reach.last shr 4)).flatMap { x -> ((fireZ + reach.first shr 4)..(fireZ + reach.last shr 4)).map { z -> world.getChunkAt(x, z) } }
            found.complete(chunks.flatMap { it.getTileEntities({ block ->
                val x = block.x - fireX
                val z = block.z - fireZ
                // The slope and the camp leave everything alone that isn't from nature.
                block.y > campGround - Ground.MAX_FOUNDATION && Earthworks.outside(x, z) <= 0 && !Earthworks.isCamp(x, z) && free(x, z)
            }, false) }.firstOrNull { it is Container && (it as? Lootable)?.lootTable == null && !it.inventory.isEmpty }?.location)
        }
        return found
    }

    /**
     * Makes the land of a town flat, see [Earthworks]. [free] says where that's allowed: not where a building or an open yard is.
     * [isNewYard] is where trees go too. In the camp and on the slope only what comes from nature changes. Safe to call again.
     */
    fun level(world: World, fireX: Int, fireZ: Int, campGround: Int, free: (Int, Int) -> Boolean, isNewYard: (Int, Int) -> Boolean, inTheWay: (Entity) -> Unit): CompletableFuture<Int> {
        val done = CompletableFuture<Int>()
        val reach = -EDGE..EDGE
        // From the outside in, so nobody looks at a hill with a hole in it.
        val columns = reach.flatMap { x -> reach.map { z -> x to z } }.sortedByDescending { (x, z) -> Earthworks.outside(x, z) }.iterator()
        var usual: Material? = null
        var total = 0
        val trees = HashMap<Block, Boolean>()
        // One further, to see if there's a lake.
        onLand(world, fireX + reach.first - 1..fireX + reach.last + 1, fireZ + reach.first - 1..fireZ + reach.last + 1, done) { task ->
            val top = usual ?: usualTop(world, fireX, fireZ).also { usual = it }
            var looked = 0
            var changed = 0
            while (columns.hasNext() && looked++ < COLUMNS_PER_TICK && changed < LEVELLED_PER_TICK) {
                val (dx, dz) = columns.next()
                if (Earthworks.outside(dx, dz) <= 0 && !free(dx, dz)) continue
                val blocks = column(world, fireX + dx, fireZ + dz, dx, dz, campGround, top, isNewYard(dx, dz)) { isTree(it, fireX, fireZ, trees) }.filter { (block, data) -> block.blockData != data }
                if (blocks.isEmpty()) continue
                val box = BoundingBox(fireX + dx.toDouble(), blocks.minOf { it.first.y }.toDouble(), fireZ + dz.toDouble(), fireX + dx + 1.0, blocks.maxOf { it.first.y } + 2.0, fireZ + dz + 1.0)
                world.getNearbyEntities(box) { (it is LivingEntity || it is Vehicle) && it !is WaterMob && it !is Enemy }.forEach(inTheWay)
                for ((block, data) in blocks) block.setBlockData(data, false)
                changed += blocks.size
            }
            total += changed
            if (columns.hasNext()) return@onLand
            task.cancel()
            done.complete(total)
        }
        return done
    }

    /** What most of the land is covered with. For where there was water or bare rock. */
    private fun usualTop(world: World, fireX: Int, fireZ: Int): Material =
        (-EDGE..EDGE step 5).flatMap { x -> (-EDGE..EDGE step 5).map { z -> world.getBlockAt(fireX + x, surface(world, fireX + x, fireZ + z), fireZ + z).type } }
            .filter { it in TOPS }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: Material.GRASS_BLOCK

    /** What changes in one column of the land. */
    private fun column(world: World, x: Int, z: Int, dx: Int, dz: Int, level: Int, usual: Material, isNewYard: Boolean, isTree: (Block) -> Boolean): List<Pair<Block, BlockData>> {
        if (Earthworks.room(dx, dz) == null) return emptyList()
        fun at(y: Int) = world.getBlockAt(x, y, z)
        val now = surface(world, x, z)
        val wet = at(now).isLiquid
        val outside = Earthworks.outside(dx, dz)
        val isCamp = Earthworks.isCamp(dx, dz)
        // A lake on the slope that's higher than the town keeps its shore, or it runs in. Right next to the town it gets a bank.
        fun lake() = SIDES.filter { it.modY == 0 && Earthworks.outside(dx + it.modX, dz + it.modZ) > 1 }
            .mapNotNull { side -> surface(world, x + side.modX, z + side.modZ).takeIf { world.getBlockAt(x + side.modX, it, z + side.modZ).isLiquid } }.maxOrNull() ?: world.minHeight
        val to = when {
            outside < 1 || now <= level -> Earthworks.target(now, dx, dz, level)
            wet && outside > 1 -> now
            else -> maxOf(Earthworks.target(now, dx, dz, level), minOf(now, lake()))
        }
        // Also what's under water counts.
        val bottom = if (wet) (now downTo maxOf(now - Earthworks.DEEPEST, world.minHeight)).firstOrNull { isGround(at(it)) } ?: now else now
        val highest = maxOf(now, world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE))
        val air = Material.AIR.createBlockData()
        val oldStep = isCamp && isStep(at(now + 1))
        // Nobody loses what's in a chest, also when it got there after we looked.
        if ((minOf(bottom, to)..highest).any { y -> at(y).let { !isFromNature(it) && (it.getState(false) as? Container)?.let { chest -> (chest as? Lootable)?.lootTable == null && !chest.inventory.isEmpty } == true } }) return emptyList()
        if (now == to && !oldStep && (!wet || outside > 1 || outside == 1 && now <= level)) {
            // Flat already. Flowers stay, a tree in a new yard doesn't.
            return if (isNewYard) (highest downTo now + 1).map(::at).filter { !it.type.isAir && (it.y > now + 1 || !it.isPassable || it.type in MARKS) }.map { it to air } else emptyList()
        }
        fun mayGo(block: Block) = when {
            // The camp has its own pile of wood, and someone can have a wall of it.
            Tag.LOGS.isTagged(block.type) -> !isCamp && isTree(block)
            else -> isFromNature(block) || isCamp && isOldPath(block)
        }
        if ((isCamp || outside > 0) && (minOf(bottom, to)..highest).any { !mayGo(at(it)) }) return emptyList()
        val own = at(now).type.takeIf { it in TOPS } ?: usual
        val below = when (own) {
            Material.SAND -> Material.SANDSTONE
            Material.RED_SAND -> Material.RED_SANDSTONE
            else -> Material.DIRT
        }.createBlockData()
        var solid = to
        while (solid > to - Earthworks.DEEPEST && solid > world.minHeight && !isGround(at(solid))) solid--
        val fill = (solid + 1..<to).map { at(it) to below } + (1..2).map { at(to - it) }.filter { it.y <= solid && Tag.BASE_STONE_OVERWORLD.isTagged(it.type) }.map { it to below }
        val top = if (solid == to && at(to).type in TOPS) emptyList() else listOf(at(to) to own.createBlockData())
        val hasPlant = own == Material.GRASS_BLOCK && !isCamp && Plot.at(dx, dz) == null && Earthworks.hasPlant(x, z)
        val plant = if (hasPlant) listOf(at(to + 1) to Material.SHORT_GRASS.createBlockData()) else emptyList()
        return (highest downTo to + 1).map(::at).filter { !it.type.isAir }.map { it to air } + fill + top + plant
    }

    /** Whether the wood this belongs to has natural leaves. [known] has the answer for what was looked at already, also when half of it is gone by now. */
    private fun isTree(log: Block, fireX: Int, fireZ: Int, known: MutableMap<Block, Boolean>): Boolean = known[log] ?: run {
        fun isNear(block: Block) = abs(block.x - fireX) <= EDGE && abs(block.z - fireZ) <= EDGE
        val group = linkedSetOf(log)
        val queue = ArrayDeque(listOf(log))
        while (queue.isNotEmpty() && group.size < MOST_LOGS) {
            val from = queue.removeFirst()
            for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) from.getRelative(dx, dy, dz).let { if (isNear(it) && Tag.LOGS.isTagged(it.type) && group.add(it)) queue += it }
        }
        val answer = group.any { part -> SIDES.any { side -> part.getRelative(side).let { isNear(it) && isNaturalLeaf(it) } } }
        for (part in group) known[part] = answer
        answer
    }

    private fun isOldPath(block: Block) = isStep(block) || Land.entries.any { it.path == block.type || it.foundation == block.type }

    /** Everything else may be someone's. */
    private fun isFromNature(block: Block): Boolean {
        val type = block.type
        return type.isAir || block.isLiquid || type in TOPS || type in WILD || type != Material.FARMLAND && type != Material.DIRT_PATH && type != Material.PACKED_MUD && isWild(type) || type.key.key.endsWith("_ore") ||
            Tag.REPLACEABLE.isTagged(type) || Tag.FLOWERS.isTagged(type) || Tag.SAPLINGS.isTagged(type) || Tag.ICE.isTagged(type) || Tag.LOGS.isTagged(type) || isNaturalLeaf(block)
    }

    /** What someone did in a yard since [copy] was made. Our own posts and sign don't count. */
    fun work(world: World, fireX: Int, fireZ: Int, plot: Plot, copy: YardCopy, then: (Earthworks.Work) -> Unit): CompletableFuture<Unit> {
        val xs = fireX + plot.area.x.first..fireX + plot.area.x.last
        val zs = fireZ + plot.area.z.first..fireZ + plot.area.z.last
        val done = CompletableFuture<Unit>()
        onLand(world, xs, zs, done) { task ->
            task.cancel()
            var placed = 0
            var dug = 0
            var marks = 0
            for (x in xs) for (z in zs) {
                val old = ground(copy, x - xs.first, z - zs.first)?.first ?: continue
                for (y in maxOf(old - 8, copy.bottom)..maxOf(copy.top, world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE))) {
                    val block = world.getBlockAt(x, y, z)
                    val type = block.type
                    val before = copy.at(x - xs.first, y, z - zs.first).substringBefore('[')
                    if (type.key.toString() == before) continue
                    val was = Material.matchMaterial(before)
                    when {
                        type in MARKS -> marks++
                        // Grass comes and goes by itself.
                        Tag.DIRT.isTagged(type) && was != null && Tag.DIRT.isTagged(was) -> {}
                        type.isAir || Tag.REPLACEABLE.isTagged(type) && !block.isLiquid || Tag.FLOWERS.isTagged(type) || isNaturalLeaf(block) -> if (was != null && isGround(was)) dug++
                        else -> placed++
                    }
                }
            }
            // Four posts of three blocks, and a sign. More is someone's fence.
            if (marks > 13) placed += marks
            // In the same tick, so nothing can be built in between.
            then(Earthworks.Work(placed, dug))
            done.complete(Unit)
        }
        return done
    }

    /** Whether a yard was flat at this height when [copy] was made. */
    fun isFlat(plot: Plot, copy: YardCopy, level: Int): Boolean =
        (0..<plot.area.width).all { x -> (0..<plot.area.depth).all { z -> ground(copy, x, z)?.first == level } }

    /** How high the land is, one number for every [step] blocks, to look at. */
    fun heights(world: World, fireX: Int, fireZ: Int, step: Int): CompletableFuture<List<List<Int>>> {
        val found = CompletableFuture<List<List<Int>>>()
        val reach = EDGE + 4
        onLand(world, fireX - reach..fireX + reach, fireZ - reach..fireZ + reach, found) { task ->
            task.cancel()
            found.complete((-reach..reach step step).map { z -> (-reach..reach step step).map { x -> surface(world, fireX + x, fireZ + z) } })
        }
        return found
    }

    /** Where the land of a town isn't flat, outside the camp, the buildings and the yards that [skip] says are someone's. */
    fun landProblems(world: World, fireX: Int, fireZ: Int, campGround: Int, skip: (Int, Int) -> Boolean): CompletableFuture<List<String>> {
        val found = CompletableFuture<List<String>>()
        val reach = -EDGE..EDGE
        onLand(world, fireX + reach.first..fireX + reach.last, fireZ + reach.first..fireZ + reach.last, found) { task ->
            task.cancel()
            val wrong = ArrayList<String>()
            for (dx in reach) for (dz in reach) {
                if (Earthworks.outside(dx, dz) > 0 || Earthworks.isCamp(dx, dz) || skip(dx, dz)) continue
                val y = surface(world, fireX + dx, fireZ + dz)
                val block = world.getBlockAt(fireX + dx, y, fireZ + dz)
                if (y != campGround) wrong += "land ${block.x} ${block.z} is at $y, not $campGround (${block.type.key.key})"
                else if (block.isLiquid) wrong += "land ${block.x} ${block.z} is ${block.type.key.key}"
                else if (Plot.at(dx, dz)?.isYard == true) (1..8).map { block.getRelative(BlockFace.UP, it) }.firstOrNull { !it.isPassable && it.type !in MARKS }?.let { wrong += "yard ${it.x} ${it.y} ${it.z} has ${it.type.key.key}" }
            }
            found.complete(wrong)
        }
        return found
    }

    /** Completes with how many blocks it changed when the last one is there. Never completes when the plugin stops halfway. [inTheWay] gets players, pets, villagers and boats out. */
    fun build(site: Site, inTheWay: (Entity) -> Unit): CompletableFuture<Int> {
        val box = BoundingBox(site.xs.first.toDouble(), site.level.toDouble() - Ground.MAX_FOUNDATION, site.zs.first.toDouble(), site.xs.last + 1.0, site.level + 30.0, site.zs.last + 1.0)
        return place(site.world, site.xs, site.zs, { plan(site) }) {
            // Fish stay: at the campfire they'd die.
            site.world.getNearbyEntities(box) { (it is LivingEntity || it is Vehicle) && it !is WaterMob }.forEach(inTheWay)
        }
    }

    /** What the ground of a yard is like now. Chests, spawners and the like are left out, so they never come back. */
    fun copyYard(world: World, fireX: Int, fireZ: Int, plot: Plot): CompletableFuture<YardCopy> {
        val xs = fireX + plot.area.x.first..fireX + plot.area.x.last
        val zs = fireZ + plot.area.z.first..fireZ + plot.area.z.last
        val found = CompletableFuture<() -> YardCopy>()
        onLand(world, xs, zs, found) { task ->
            task.cancel()
            val chunks = ((xs.first shr 4)..(xs.last shr 4)).flatMap { x -> ((zs.first shr 4)..(zs.last shr 4)).map { z -> world.getChunkAt(x, z) } }
            val special = chunks.flatMap { it.getTileEntities({ true }, false) }.mapTo(HashSet()) { Triple(it.x, it.y, it.z) }
            val snapshots = chunks.associate { (it.x to it.z) to it.getChunkSnapshot(false, false, false) }
            val top = xs.maxOf { x -> zs.maxOf { z -> world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE) } }
            // Reading them can be done anywhere, so the server doesn't wait for it.
            found.complete {
                val names = HashMap<BlockData, String>()
                YardCopy.make(world.minHeight, top, plot.area.width, plot.area.depth) { dx, y, dz ->
                    val x = xs.first + dx
                    val z = zs.first + dz
                    if (Triple(x, y, z) in special) YardCopy.AIR
                    else names.getOrPut(snapshots.getValue((x shr 4) to (z shr 4)).getBlockData(x and 15, y, z and 15)) { snapshots.getValue((x shr 4) to (z shr 4)).getBlockData(x and 15, y, z and 15).asString }
                }
            }
        }
        return found.thenApplyAsync { it() }
    }

    /**
     * Makes a yard what it was in [copy], from the top down. Everything in chests is deleted. [moveOut] gets players and animals out;
     * frames, stands, minecarts, boats and items that lie around are deleted too. Safe to call again after a restart.
     */
    fun clearYard(world: World, fireX: Int, fireZ: Int, plot: Plot, copy: YardCopy, moveOut: (Entity) -> Unit): CompletableFuture<Int> {
        val xs = fireX + plot.area.x.first..fireX + plot.area.x.last
        val zs = fireZ + plot.area.z.first..fireZ + plot.area.z.last
        val box = BoundingBox(xs.first.toDouble(), world.minHeight.toDouble(), zs.first.toDouble(), xs.last + 1.0, world.maxHeight + 64.0, zs.last + 1.0)
        val blocks = HashMap<String, BlockData>()
        val done = CompletableFuture<Int>()
        var work: Iterator<Triple<Int, Int, Int>>? = null
        var total = 0
        var ticks = 0
        fun empty() {
            for (entity in world.getNearbyEntities(box) { it.location.blockX in xs && it.location.blockZ in zs }) when (entity) {
                is Hanging, is ArmorStand, is Item, is EnderCrystal, is FallingBlock, is TNTPrimed, is Minecart, is Boat -> {
                    // A minecart or boat drops what's in it, also when it's deleted.
                    (entity as? InventoryHolder)?.inventory?.clear()
                    entity.eject()
                    entity.remove()
                }
                is LivingEntity -> if (entity !is WaterMob) moveOut(entity)
            }
        }
        onLand(world, xs, zs, done) { task ->
            val left = work ?: run {
                val top = maxOf(copy.top, xs.maxOf { x -> zs.maxOf { z -> world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE) } })
                (top downTo copy.bottom).asSequence().flatMap { y -> zs.asSequence().flatMap { z -> xs.asSequence().map { x -> Triple(x, y, z) } } }.iterator().also { work = it }
            }
            if (ticks++ % 10 == 0) empty()
            var looked = 0
            var changed = 0
            while (left.hasNext() && looked++ < LOOKED_AT_PER_TICK && changed < CLEARED_PER_TICK) {
                val (x, y, z) = left.next()
                val kind = copy.at(x - xs.first, y, z - zs.first)
                val block = world.getBlockAt(x, y, z)
                if (isThere(block.blockData, blocks.getOrPut(kind) { plugin.server.createBlockData(kind) })) continue
                val instead = YardCopy.instead(kind)
                val data = blocks.getOrPut(instead) { plugin.server.createBlockData(instead) }
                if (isThere(block.blockData, data)) continue
                (block.getState(false) as? BlockInventoryHolder)?.inventory?.clear()
                block.setBlockData(data, false)
                changed++
            }
            total += changed
            if (left.hasNext()) return@onLand
            empty()
            task.cancel()
            done.complete(total)
        }
        return done
    }

    /**
     * Lantern posts in the corners of a yard, and a sign at the one closest to the fire. Only where the ground is still what it
     * was in [copy] and nothing is in the way, so never in something a player built. The answer is how many posts there are.
     */
    fun markYard(world: World, fireX: Int, fireZ: Int, plot: Plot, copy: YardCopy, text: List<Component>): CompletableFuture<Int> {
        val xs = fireX + plot.area.x.first..fireX + plot.area.x.last
        val zs = fireZ + plot.area.z.first..fireZ + plot.area.z.last
        val done = CompletableFuture<Int>()
        onLand(world, xs, zs, done) { task ->
            task.cancel()
            val fence = Material.OAK_FENCE.createBlockData()
            /** The first free block above the old ground, or null when the ground isn't the same anymore. */
            fun foot(x: Int, z: Int): Block? {
                val (y, kind) = ground(copy, x - plot.area.x.first, z - plot.area.z.first) ?: return null
                val ground = world.getBlockAt(fireX + x, y, fireZ + z)
                return ground.getRelative(BlockFace.UP).takeIf { ground.type == kind || Tag.DIRT.isTagged(ground.type) && Tag.DIRT.isTagged(kind) }
            }
            fun post(x: Int, z: Int, inWater: Boolean): Boolean {
                val foot = foot(x, z) ?: return false
                // It's there already when the server stopped right after placing it.
                if (foot.type == Material.OAK_FENCE) return generateSequence(foot) { it.getRelative(BlockFace.UP) }.first { it.type != Material.OAK_FENCE }.type == Material.LANTERN
                val water = generateSequence(foot) { it.getRelative(BlockFace.UP) }.takeWhile { it.type in WATER }.count()
                if (water > 0 && !inWater) return false
                val blocks = (0..water + 2).map { foot.getRelative(BlockFace.UP, it) }
                if (!blocks.drop(water).all(::isFree)) return false
                for ((i, block) in blocks.withIndex()) block.setBlockData(when {
                    i == blocks.lastIndex -> Material.LANTERN.createBlockData()
                    i < water -> Material.OAK_FENCE.createBlockData { (it as Waterlogged).isWaterlogged = true }
                    else -> fence
                }, false)
                return true
            }
            val posts = YardMarks.posts(plot).map { spots -> spots.firstOrNull { (x, z) -> post(x, z, false) } ?: spots.firstOrNull { (x, z) -> post(x, z, true) } }
            posts[0]?.let { (x, z) -> YardMarks.signs(plot, x, z) }?.mapNotNull { (x, z) -> foot(x, z) }?.let { spots ->
                if (spots.any { it.type == Material.OAK_SIGN }) return@let
                val spot = spots.firstOrNull { isFree(it) && isFree(it.getRelative(BlockFace.UP)) } ?: return@let
                // You read it when you come from the fire.
                spot.setBlockData(Material.OAK_SIGN.createBlockData { (it as Rotatable).rotation = if (plot.area.x.first > 0) BlockFace.NORTH_WEST else BlockFace.SOUTH_EAST }, false)
                val sign = spot.state as Sign
                text.forEachIndexed { line, words -> sign.getSide(Side.FRONT).line(line, words) }
                sign.isWaxed = true
                sign.update(true, false)
            }
            done.complete(posts.count { it != null })
        }
        return done
    }

    /** The height and kind of the ground in a yard before anyone built there. [x] and [z] count from its corner. */
    private fun ground(copy: YardCopy, x: Int, z: Int): Pair<Int, Material>? = (copy.top downTo copy.bottom).firstNotNullOfOrNull { y ->
        Material.matchMaterial(copy.at(x, y, z).substringBefore('['))?.takeIf(::isGround)?.let { y to it }
    }

    /** Air, or something wild a post can take the place of. */
    private fun isFree(block: Block) =
        !block.isLiquid && (block.type.isAir || Tag.REPLACEABLE.isTagged(block.type) || Tag.FLOWERS.isTagged(block.type) && block.isPassable || isNaturalLeaf(block))

    /** The paths to all buildings of [stage]. [campGround] is the block under the campfire, [level] that of each building. */
    fun pave(world: World, fireX: Int, fireZ: Int, campGround: Int, stage: Int, land: Land, level: (Plot) -> Int): CompletableFuture<Int> {
        val cells = Paths.cells(stage, campGround, level)
        if (cells.isEmpty()) return CompletableFuture.completedFuture(0)
        val xs = fireX + cells.minOf { it.x }..fireX + cells.maxOf { it.x }
        val zs = fireZ + cells.minOf { it.z }..fireZ + cells.maxOf { it.z }
        return place(world, xs, zs, {
            campPaths(world, fireX, fireZ, campGround, cells).flatMap { campPathBlocks(it, land) } + cells.filter { it.y != null }.flatMap { pathBlocks(world, fireX + it.x, fireZ + it.z, it, land) }
        }) {}
    }

    private fun pathBlocks(world: World, x: Int, z: Int, cell: Paths.Cell, land: Land): List<Pair<Block, BlockData>> {
        val air = Material.AIR.createBlockData()
        val path = land.path.createBlockData()
        val y = cell.y!!
        val top = if (cell.stairs == null) path else land.steps.createBlockData { (it as Stairs).facing = cell.stairs }
        val stone = land.foundation.createBlockData()
        // The rest of a hill too, or it hangs right over your head.
        val hill = generateSequence(y + HEADROOM) { it + 1 }.takeWhile { it < world.maxHeight && isGround(world.getBlockAt(x, it, z)) }.lastOrNull() ?: y
        return (maxOf(y + HEADROOM, hill) downTo y + 1).map { world.getBlockAt(x, it, z) to air } +
            Ground.column(solid(world, x, z, y), y, 1).foundation.map { world.getBlockAt(x, it, z) to stone } +
            (world.getBlockAt(x, y, z) to top)
    }

    /** A block of a path through the camp. [ground] is what you walk on there now, and [row] what it should be. */
    private class CampPath(val ground: Block, val row: Paths.Row, val outward: BlockFace)

    /** Where the paths go through the camp. Only over bare ground, never a tent or something that stands there. */
    private fun campPaths(world: World, fireX: Int, fireZ: Int, campGround: Int, cells: List<Paths.Cell>): List<CampPath> =
        cells.filter { it.y == null }.groupBy { outward(it) }.flatMap { (outward, side) ->
            val rows = side.groupBy { maxOf(abs(it.x), abs(it.z)) }.toSortedMap().values.map { row -> row.mapNotNull { bareGround(world, fireX + it.x, campGround, fireZ + it.z) } }
            val heights = rows.map { row -> row.map { height(it, outward) }.sorted().let { it.getOrNull(it.size / 2) } }
            Paths.overHills(heights, campGround).zip(rows).flatMap { (row, grounds) -> grounds.map { CampPath(it, row, outward) } }
        }

    private fun outward(cell: Paths.Cell) = when {
        cell.z >= Paths.START -> BlockFace.SOUTH
        cell.z <= -Paths.START -> BlockFace.NORTH
        cell.x > 0 -> BlockFace.EAST
        else -> BlockFace.WEST
    }

    /** The ground of the camp, or a step that was made there before. Null when something stands on it. */
    private fun bareGround(world: World, x: Int, campGround: Int, z: Int): Block? {
        val ground = floor(world, x, campGround, z)
        val above = ground.getRelative(BlockFace.UP)
        if (isStep(above)) return above
        return ground.takeIf { isWild(it.type) && above.isPassable && !above.isLiquid }
    }

    /** What you walk on at about this height. Not the highest ground: part of a hill can hang over the camp like a roof. */
    private fun floor(world: World, x: Int, y: Int, z: Int): Block {
        val here = world.getBlockAt(x, y, z)
        if (isGround(here)) return generateSequence(here) { it.getRelative(BlockFace.UP) }.takeWhile { it.y < world.maxHeight && isGround(it) }.last()
        return generateSequence(here) { it.getRelative(BlockFace.DOWN) }.first { isGround(it) || it.isLiquid || it.y <= world.minHeight }
    }

    private fun isStep(block: Block) = Land.entries.any { it.steps == block.type }

    /** A step down is as high as the row before it. */
    private fun height(ground: Block, outward: BlockFace) = if ((ground.blockData as? Stairs)?.facing == outward.oppositeFace) ground.y - 1 else ground.y

    private fun campPathBlocks(path: CampPath, land: Land): List<Pair<Block, BlockData>> {
        val air = Material.AIR.createBlockData()
        val y = path.row.y
        val now = path.ground
        fun at(height: Int) = now.world.getBlockAt(now.x, height, now.z)
        val top = if (path.row.step == 0) land.path.createBlockData()
            else land.steps.createBlockData { (it as Stairs).facing = if (path.row.step > 0) path.outward else path.outward.oppositeFace }
        val isSame = now.y == y && path.row.step == 0
        val clear = (maxOf(now.y + 1, if (isSame) y + 1 else y + HEADROOM) downTo y + 1).map(::at).filter { it.isPassable || isWild(it.type) || isStep(it) || isNaturalLeaf(it) }
        // The ground itself goes under a path that's higher, and grass doesn't live under a block.
        val fill = (now.y..<y).map { at(it) to land.foundation.createBlockData() }
        return clear.map { it to air } + fill + (at(y) to top)
    }

    /** Ground the world made by itself. */
    private fun isWild(type: Material) = isEarth(type) || Tag.BASE_STONE_OVERWORLD.isTagged(type) || Tag.TERRACOTTA.isTagged(type) || type == Material.SANDSTONE || type == Material.RED_SANDSTONE

    /** Where you'd have to jump or couldn't get through on the way from the fire. */
    private fun campPathProblems(world: World, fireX: Int, fireZ: Int, campGround: Int, cells: List<Paths.Cell>): List<String> =
        campPaths(world, fireX, fireZ, campGround, cells).mapNotNull { path ->
            val now = path.ground
            val facing = (now.blockData as? Stairs)?.facing
            val wanted = if (path.row.step == 0) null else if (path.row.step > 0) path.outward else path.outward.oppositeFace
            if (now.y == path.row.y && facing == wanted) null else "camp path ${now.x} ${now.y} ${now.z} should be at ${path.row.y}${if (wanted != null) " with a step" else ""}"
        }

    /**
     * What's wrong with a finished building: blocks that are missing or changed, that would drop off at the next touch, water
     * that runs away and things on the ground. For tests: it wakes the water up first and looks again a few seconds later.
     */
    fun problems(site: Site): CompletableFuture<List<String>> {
        val found = CompletableFuture<List<String>>()
        var ticks = 0
        onLand(site.world, site.xs, site.zs, found) { task ->
            if (ticks++ == 0) for ((block, _) in plan(site)) if (block.isLiquid) block.fluidTick()
            if (ticks < 80) return@onLand
            task.cancel()
            // The last one for a block is what should stand there. Before it there can be air, to clear a block that changed a little,
            // like a fence that reaches for the hill next to it.
            val wrong = plan(site).toMap().mapNotNull { (block, data) ->
                val where = "${site.plot} ${block.x} ${block.y} ${block.z}"
                when {
                    block.type != data.material && !isThere(block.blockData, data) -> "$where is ${block.type.key.key}, not ${data.material.key.key}"
                    !block.type.isAir && !block.blockData.isSupported(block) -> "$where ${block.type.key.key} would drop off"
                    else -> null
                }
            }
            val box = BoundingBox(site.xs.first - 1.0, site.level - 2.0, site.zs.first - 1.0, site.xs.last + 2.0, site.level + 20.0, site.zs.last + 2.0)
            val items = site.world.getNearbyEntities(box) { it is Item && it.itemStack.type !in FROM_A_LAKE }.map {
                val item = (it as Item).itemStack
                "${site.plot} dropped ${item.amount} ${item.type.key.key} at ${it.location.blockX} ${it.location.blockY} ${it.location.blockZ}"
            }
            found.complete(wrong + items)
        }
        return found
    }

    /** Where you couldn't walk from the camp to a door: a missing path, a step without stairs, or something above it. */
    fun pathProblems(world: World, fireX: Int, fireZ: Int, campGround: Int, stage: Int, land: Land, level: (Plot) -> Int): CompletableFuture<List<String>> {
        val all = Paths.cells(stage, campGround, level)
        val cells = all.filter { it.y != null }
        val found = CompletableFuture<List<String>>()
        onLand(world, fireX + cells.minOf { it.x }..fireX + cells.maxOf { it.x }, fireZ + cells.minOf { it.z }..fireZ + cells.maxOf { it.z }, found) { task ->
            task.cancel()
            found.complete(campPathProblems(world, fireX, fireZ, campGround, all) + cells.mapNotNull { cell ->
                val block = world.getBlockAt(fireX + cell.x, cell.y!!, fireZ + cell.z)
                val wanted = if (cell.stairs == null) land.path else land.steps
                val above = (1..2).map { block.getRelative(BlockFace.UP, it) }
                val where = "path ${block.x} ${block.y} ${block.z}"
                if (block.type != wanted) "$where is ${block.type.key.key}, not ${wanted.key.key}"
                else above.firstOrNull { !it.isPassable || it.isLiquid }?.let { "$where has ${it.type.key.key} above it" }
            })
        }
        return found
    }

    /**
     * Takes away what's left of trees that stood half on a plot or path, and lets their leaves fall. Only wood with natural leaves
     * that stands on nothing, so never something a player built, and nothing in a yard. The answer is how many logs that were.
     */
    fun clearHalfTrees(world: World, fireX: Int, fireZ: Int, campGround: Int, skip: (Int, Int) -> Boolean): CompletableFuture<Int> = trees(world, fireX, fireZ, campGround, skip) { half, leaves ->
        for (block in half) block.setType(Material.AIR, true)
        // Blocks are placed without telling the ones next to them, so leaves don't know yet that their tree is gone.
        for (leaf in leaves) if (Tag.LEAVES.isTagged(leaf.type)) leaf.tick()
    }

    /** Where half trees are, for tests. */
    fun halfTrees(world: World, fireX: Int, fireZ: Int, campGround: Int, skip: (Int, Int) -> Boolean): CompletableFuture<List<String>> {
        val found = ArrayList<String>()
        return trees(world, fireX, fireZ, campGround, skip) { half, _ -> half.mapTo(found) { "half a tree at ${it.x} ${it.y} ${it.z}" } }.thenApply { found }
    }

    private fun trees(world: World, fireX: Int, fireZ: Int, campGround: Int, skip: (Int, Int) -> Boolean, then: (List<Block>, List<Block>) -> Unit): CompletableFuture<Int> {
        val done = CompletableFuture<Int>()
        val reach = -EDGE..EDGE
        val columns = reach.flatMap { x -> reach.map { z -> x to z } }.filter { (x, z) -> !skip(x, z) && !Plot.CAMP.contains(x, z) }.iterator()
        val logs = HashSet<Block>()
        val leaves = ArrayList<Block>()
        onLand(world, fireX + reach.first..fireX + reach.last, fireZ + reach.first..fireZ + reach.last, done) { task ->
            repeat(COLUMNS_PER_TICK) {
                if (!columns.hasNext()) return@repeat
                val (x, z) = columns.next()
                for (y in campGround - Ground.MAX_FOUNDATION..world.getHighestBlockYAt(fireX + x, fireZ + z, HeightMap.WORLD_SURFACE)) {
                    val block = world.getBlockAt(fireX + x, y, fireZ + z)
                    if (Tag.LOGS.isTagged(block.type)) logs += block
                    else if (isNaturalLeaf(block)) leaves += block
                }
            }
            if (columns.hasNext()) return@onLand
            task.cancel()
            val half = groups(logs).filter { group -> group.none { stands(it, fireX, fireZ) } && group.any { log -> SIDES.any { isNaturalLeaf(log.getRelative(it)) } } }.flatten()
            then(half, leaves)
            done.complete(half.size)
        }
        return done
    }

    private fun isNaturalLeaf(block: Block) = (block.blockData as? Leaves)?.isPersistent == false

    /** On the ground, or it may go on somewhere we don't look: past the edge of the land, or in a yard. */
    private fun stands(log: Block, fireX: Int, fireZ: Int): Boolean {
        if (isGround(log.getRelative(BlockFace.DOWN))) return true
        return (-1..1).any { dx -> (-1..1).any { dz ->
            val x = log.x + dx - fireX
            val z = log.z + dz - fireZ
            x !in -EDGE..EDGE || z !in -EDGE..EDGE ||
                Plot.at(x, z)?.isYard == true && (-1..1).any { dy -> Tag.LOGS.isTagged(log.getRelative(dx, dy, dz).type) }
        } }
    }

    /** Logs that touch, also at a corner, are one tree. */
    private fun groups(logs: Set<Block>): List<List<Block>> {
        val left = HashSet(logs)
        val groups = ArrayList<List<Block>>()
        while (left.isNotEmpty()) {
            val group = arrayListOf(left.first().also(left::remove))
            var next = 0
            while (next < group.size) {
                val log = group[next++]
                for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) log.getRelative(dx, dy, dz).let { if (left.remove(it)) group += it }
            }
            groups += group
        }
        return groups
    }

    /** Places what [plan] says, a few blocks per tick. [check] runs twice a second. */
    private fun place(world: World, xs: IntRange, zs: IntRange, plan: () -> List<Pair<Block, BlockData>>, check: () -> Unit): CompletableFuture<Int> {
        val done = CompletableFuture<Int>()
        var total = 0
        var work: Iterator<Pair<Block, BlockData>>? = null
        var ticks = 0
        onLand(world, xs, zs, done) { task ->
            val left = work ?: plan().iterator().also { work = it }
            if (ticks++ % 10 == 0) check()
            var changed = 0
            while (changed < BLOCKS_PER_TICK && left.hasNext()) {
                val (block, data) = left.next()
                if (isThere(block.blockData, data)) continue
                // No physics: nothing may fall, flow or drop before the rest is there.
                block.setBlockData(data, false)
                changed++
            }
            total += changed
            if (!left.hasNext()) {
                task.cancel()
                done.complete(total)
            }
        }
        return done
    }

    /** Also when it has lived a little since: a crop grew, the soil got wet, or grass came over the dirt. */
    private fun isThere(now: BlockData, wanted: BlockData): Boolean =
        now == wanted || now.material == wanted.material && (now is Ageable || now is Farmland) || now.material == Material.GRASS_BLOCK && wanted.material == Material.DIRT

    /** Every block in the right order: clear from the top, then the foundation, then the building. */
    private fun plan(site: Site): List<Pair<Block, BlockData>> {
        val design = design(site)
        val world = site.world
        val turn = Turn.of(site.plot.area)
        val rotation = when (turn) {
            Turn.NONE -> StructureRotation.NONE
            Turn.CLOCKWISE -> StructureRotation.CLOCKWISE_90
            Turn.HALF -> StructureRotation.CLOCKWISE_180
            Turn.COUNTERCLOCKWISE -> StructureRotation.COUNTERCLOCKWISE_90
        }
        val building = design.parts.map { part ->
            val (dx, dz) = turn.place(part.x, part.z, design.width, design.depth)
            world.getBlockAt(site.xs.first + dx, site.level + part.y, site.zs.first + dz) to part.data.clone().apply { rotate(rotation) }
        }
        val wanted = building.toMap()
        val air = Material.AIR.createBlockData()
        val stone = site.land.foundation.createBlockData()
        val clear = ArrayList<Pair<Block, BlockData>>()
        val foundation = ArrayList<Pair<Block, BlockData>>()
        for (x in site.xs) for (z in site.zs) {
            val column = Ground.column(solid(world, x, z, site.level), site.level, design.height)
            val top = maxOf(column.dig.last, world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE))
            for (y in site.level..top) {
                val block = world.getBlockAt(x, y, z)
                val data = wanted[block]
                // Also what's left of a hill where something small comes later: grass under it would die in the meantime.
                if (data == null || y > site.level && !isThere(block.blockData, data)) clear += block to air
            }
            for (y in column.foundation) foundation += world.getBlockAt(x, y, z) to stone
        }
        return clear.sortedByDescending { it.first.y } + foundation.sortedBy { it.first.y } +
            BuildOrder.sort(building, { it.second.material.key.key }, { it.first.y })
    }

    private fun design(site: Site): Design = designs.computeIfAbsent("${site.land}/${site.file}/${site.colour}") {
        val path = "buildings/${site.land.name.lowercase()}/${site.file}.nbt"
        val structure = (plugin.getResource(path) ?: error("$path isn't in the jar")).use(plugin.server.structureManager::loadStructure)
        val blocks = structure.palettes.first().blocks
        val covered = blocks.filter { it.type.isOccluding || Tag.STAIRS.isTagged(it.type) || Tag.SLABS.isTagged(it.type) }.mapTo(HashSet()) { Triple(it.x, it.y - 1, it.z) }
        val parts = blocks.map { block ->
            // The files are light blue wherever the town's own colour goes.
            val data = block.blockData.asString.replace("minecraft:light_blue_", "minecraft:${site.colour}_")
            // Grass under a wall turns into dirt anyway.
            val dies = block.type == Material.GRASS_BLOCK && Triple(block.x, block.y, block.z) in covered
            Part(block.x, block.y, block.z, if (dies) Material.DIRT.createBlockData() else plugin.server.createBlockData(data))
        }
        Design(structure.size.blockX, structure.size.blockY, structure.size.blockZ, parts)
    }

    /** The ground or the water on it, without trees and plants. */
    private fun surface(world: World, x: Int, z: Int): Int {
        var y = world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE)
        while (y > world.minHeight && world.getBlockAt(x, y, z).let { !it.isLiquid && !isGround(it) }) y--
        return y
    }

    /** The highest ground below [level], so also the bottom of a lake. */
    private fun solid(world: World, x: Int, z: Int, level: Int): Int {
        var y = level - 1
        while (y > level - 1 - Ground.MAX_FOUNDATION && y > world.minHeight && !isGround(world.getBlockAt(x, y, z))) y--
        return y
    }

    private fun isEarth(type: Material) = Tag.DIRT.isTagged(type) || Tag.SAND.isTagged(type) || type in EARTH

    private fun isGround(block: Block) = isGround(block.type)

    private fun isGround(type: Material) = (type.isOccluding || type in EARTH) && !Tag.LOGS.isTagged(type) && !Tag.LEAVES.isTagged(type)

    /**
     * Runs [work] every tick on the region that has this land, until it cancels the task. The land stays loaded until then. On
     * Folia the chunks can belong to different regions for a moment, then it waits.
     */
    private fun onLand(world: World, xs: IntRange, zs: IntRange, result: CompletableFuture<*>, work: (ScheduledTask) -> Unit) {
        val chunks = ((xs.first shr 4)..(xs.last shr 4)).flatMap { x -> ((zs.first shr 4)..(zs.last shr 4)).map { z -> x to z } }
        CompletableFuture.allOf(*chunks.map { (x, z) -> world.getChunkAtAsync(x, z) }.toTypedArray()).thenRun {
            if (!plugin.isEnabled) return@thenRun
            for ((x, z) in chunks) hold(world, x, z)
            result.whenComplete { _, _ -> for ((x, z) in chunks) release(world, x, z) }
            plugin.server.regionScheduler.runAtFixedRate(plugin, world, chunks[0].first, chunks[0].second, { task ->
                if (chunks.all { (x, z) -> world.isChunkLoaded(x, z) && plugin.server.isOwnedByCurrentRegion(world, x, z) }) {
                    try {
                        work(task)
                    } catch (e: Exception) {
                        task.cancel()
                        result.completeExceptionally(e)
                    }
                }
            }, 1, 1)
        }.exceptionally { error ->
            // Without this nobody would ever hear that it stopped.
            result.completeExceptionally(error)
            null
        }
    }

    /** How many jobs need a chunk. The next job often starts before the last one lets go, and the server only knows one ticket per plugin. */
    private val held = ConcurrentHashMap<Triple<UUID, Int, Int>, Int>()

    private fun hold(world: World, x: Int, z: Int) {
        held.compute(Triple(world.uid, x, z)) { _, jobs ->
            if (jobs == null) world.addPluginChunkTicket(x, z, plugin)
            (jobs ?: 0) + 1
        }
    }

    private fun release(world: World, x: Int, z: Int) {
        held.computeIfPresent(Triple(world.uid, x, z)) { _, jobs ->
            if (jobs == 1 && plugin.isEnabled) world.removePluginChunkTicket(x, z, plugin)
            if (jobs == 1) null else jobs - 1
        }
    }

    private companion object {
        /** A house takes a few seconds, so you can watch it appear. */
        const val BLOCKS_PER_TICK = 8
        const val HEADROOM = 3
        /** As far as the slope around a town goes. */
        const val EDGE = Plot.REACH + Earthworks.SLOPE
        /** Making the land flat: a hill is gone in about half a minute. */
        const val LEVELLED_PER_TICK = 80
        /** More than the biggest tree. */
        const val MOST_LOGS = 600
        /** The ground you walk on in the wild. Anything else gets the usual one on top. */
        val TOPS = setOf(Material.GRASS_BLOCK, Material.PODZOL, Material.MYCELIUM, Material.COARSE_DIRT, Material.SAND, Material.RED_SAND, Material.SNOW_BLOCK, Material.MUD, Material.MOSS_BLOCK)
        val WILD = setOf(Material.GRAVEL, Material.CLAY, Material.CALCITE, Material.POWDER_SNOW, Material.CACTUS, Material.CACTUS_FLOWER, Material.SUGAR_CANE, Material.BAMBOO, Material.BAMBOO_SAPLING, Material.PUMPKIN, Material.MELON,
            Material.BEE_NEST, Material.BROWN_MUSHROOM, Material.RED_MUSHROOM, Material.BROWN_MUSHROOM_BLOCK, Material.RED_MUSHROOM_BLOCK, Material.MUSHROOM_STEM, Material.SWEET_BERRY_BUSH, Material.COCOA,
            Material.LILY_PAD, Material.KELP, Material.KELP_PLANT, Material.MAGMA_BLOCK, Material.OBSIDIAN, Material.MANGROVE_ROOTS, Material.MUDDY_MANGROVE_ROOTS, Material.AZALEA, Material.FLOWERING_AZALEA, Material.MOSS_CARPET, Material.BIG_DRIPLEAF,
            Material.BIG_DRIPLEAF_STEM, Material.SMALL_DRIPLEAF, Material.POINTED_DRIPSTONE, Material.DRIPSTONE_BLOCK, Material.COBWEB, Material.PINK_PETALS, Material.WILDFLOWERS, Material.LEAF_LITTER, Material.FIREFLY_BUSH)
        /** Our own posts and sign. */
        val MARKS = setOf(Material.OAK_FENCE, Material.LANTERN, Material.OAK_SIGN)
        /** Clearing a yard: half a minute at most. */
        const val LOOKED_AT_PER_TICK = 3000
        const val CLEARED_PER_TICK = 100
        /** Of the whole land, when looking for trees: 15 ticks or so. */
        const val COLUMNS_PER_TICK = 200
        val SIDES = listOf(BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)
        val WATER = setOf(Material.WATER, Material.SEAGRASS, Material.TALL_SEAGRASS, Material.KELP, Material.KELP_PLANT)
        /** What was swimming where the building is now. */
        val FROM_A_LAKE = setOf(Material.COD, Material.SALMON, Material.TROPICAL_FISH, Material.PUFFERFISH, Material.INK_SAC, Material.GLOW_INK_SAC, Material.BONE_MEAL, Material.KELP, Material.SEAGRASS)
        /** Also ground, though these aren't full blocks or in one of the game's lists. */
        val EARTH = setOf(Material.DIRT_PATH, Material.FARMLAND, Material.PACKED_MUD, Material.SNOW_BLOCK, Material.GRAVEL, Material.GRASS_BLOCK)
    }
}
