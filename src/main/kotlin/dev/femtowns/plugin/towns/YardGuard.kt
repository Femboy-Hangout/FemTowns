package dev.femtowns.plugin.towns

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.buildings.BuildRegistry
import dev.femtowns.plugin.buildings.Plot
import org.bukkit.GameMode
import org.bukkit.HeightMap
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Tag
import org.bukkit.block.Block
import org.bukkit.block.data.Directional
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.EnderCrystal
import org.bukkit.entity.Entity
import org.bukkit.entity.Hanging
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDispenseEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.block.BlockFertilizeEvent
import org.bukkit.event.block.BlockFormEvent
import org.bukkit.event.block.BlockFromToEvent
import org.bukkit.event.block.BlockIgniteEvent
import org.bukkit.event.block.BlockMultiPlaceEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.BlockSpreadEvent
import org.bukkit.event.block.SpongeAbsorbEvent
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntityInteractEvent
import org.bukkit.event.entity.EntityPlaceEvent
import org.bukkit.event.hanging.HangingBreakByEntityEvent
import org.bukkit.event.hanging.HangingPlaceEvent
import org.bukkit.event.player.PlayerArmorStandManipulateEvent
import org.bukkit.event.player.PlayerBucketEmptyEvent
import org.bukkit.event.player.PlayerBucketFillEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.world.StructureGrowEvent
import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Founders and helpers build in their yards and nowhere else in the town. Lands only knows "may build in this land" or not, so
 * everything outside the yards is refused here. It also keeps water, pistons and the like from crossing a yard's edge.
 * Staff in creative can build everywhere.
 */
class YardGuard(private val plugin: Plugin, private val towns: TownRegistry, private val builds: BuildRegistry?) : Listener {
    private val lastTold = ConcurrentHashMap<UUID, Long>()

    private fun town(block: Block) = towns.at(block.world.uid, block.x, block.z)

    /** The yard this block is in, if there's one yet. */
    private fun yard(town: Town?, block: Block): Pair<Int, Plot>? {
        if (town == null || !Plot.canBuild(town.stage, block.x - town.x, block.z - town.z)) return null
        val plot = Plot.at(block.x - town.x, block.z - town.z)!!
        return if (builds?.isClosed(town.camp, plot) == true) null else town.id to plot
    }

    private fun yard(block: Block) = yard(town(block), block)

    /** From a yard to somewhere else, or the other way. */
    private fun crosses(from: Block, to: Block) = yard(from) != yard(to)

    private fun isStaff(player: Player) = player.gameMode == GameMode.CREATIVE && player.hasPermission("femtowns.admin")

    /** Why [player] can't change this block, or null when they can. */
    private fun refusal(player: Player, block: Block): Pair<String, Town>? {
        val town = town(block) ?: return null
        if (isStaff(player)) return null
        val key = when {
            !town.isFounder(player.uniqueId) && !town.isHelper(player.uniqueId) -> "yard.not-yours"
            town.stage < 2 -> "yard.later"
            yard(town, block) == null -> if (Plot.canBuild(town.stage, block.x - town.x, block.z - town.z)) "yard.soon" else "yard.outside"
            else -> return null
        }
        return key to town
    }

    private fun protect(event: Cancellable, player: Player, vararg blocks: Block) {
        val (key, town) = blocks.firstNotNullOfOrNull { refusal(player, it) } ?: return
        event.isCancelled = true
        tell(player, key, town)
    }

    private fun tell(player: Player, key: String, town: Town) {
        val now = System.currentTimeMillis()
        if (now - (lastTold[player.uniqueId] ?: 0) < 2000) return
        lastTold[player.uniqueId] = now
        player.sendMessage(Messages.chat(key, "town" to town.name, "direction" to Upgrades.yards(town)))
        if (key == "yard.outside") show(player, town, seconds = 15)
    }

    @EventHandler fun quit(event: PlayerQuitEvent) { lastTold.remove(event.player.uniqueId) }

    // What players do.

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun breaking(event: BlockBreakEvent) = protect(event, event.player, event.block)

    /** Before there's a yard Lands says no first, and doesn't tell the founder what to do about it. */
    @EventHandler(priority = EventPriority.MONITOR)
    fun refused(event: BlockBreakEvent) { if (event.isCancelled) explain(event.player, event.block) }

    @EventHandler(priority = EventPriority.MONITOR)
    fun refused(event: BlockPlaceEvent) { if (event.isCancelled) explain(event.player, event.block) }

    private fun explain(player: Player, block: Block) {
        val (key, town) = refusal(player, block) ?: return
        if (key == "yard.later") tell(player, key, town)
    }

    /** A bed or a door is more than one block. */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun placing(event: BlockPlaceEvent) =
        protect(event, event.player, event.block, *(event as? BlockMultiPlaceEvent)?.replacedBlockStates.orEmpty().map { it.block }.toTypedArray())

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun emptying(event: PlayerBucketEmptyEvent) = protect(event, event.player, event.block)

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun filling(event: PlayerBucketFillEvent) = protect(event, event.player, event.block)

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun lighting(event: BlockIgniteEvent) { event.player?.let { protect(event, it, event.block) } }

    /** Bone meal also grows things on the blocks around it. */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun fertilizing(event: BlockFertilizeEvent) {
        val player = event.player
        if (player != null) protect(event, player, event.block)
        if (player == null || !isStaff(player)) event.blocks.removeIf { crosses(event.block, it.block) }
    }

    /** Doors, chests, beds and buttons work everywhere. Clicks that change the block don't, like an axe on a log or a hoe on the ground. */
    @EventHandler(priority = EventPriority.LOW)
    fun using(event: PlayerInteractEvent) {
        val block = event.clickedBlock ?: return
        if (event.action == Action.LEFT_CLICK_BLOCK) return
        val type = block.type
        val changesBlock = type in CHANGED_BY_CLICKING || CHANGED_TAGS.any { it.isTagged(type) }
        val changesWithItem = event.item?.type?.let { item -> item in CHANGE_BLOCKS || ITEM_TAGS.any { it.isTagged(item) } || item.name.endsWith("_SPAWN_EGG") || item.name.endsWith("_DYE") } == true
        // Walking over crops.
        val stepsOn = event.action == Action.PHYSICAL && (type == Material.FARMLAND || type == Material.TURTLE_EGG)
        if (event.action == Action.PHYSICAL && !stepsOn || !changesBlock && !changesWithItem && !stepsOn) return
        val (key, town) = refusal(event.player, block) ?: return
        if (changesBlock || stepsOn) event.setUseInteractedBlock(Event.Result.DENY)
        if (changesWithItem) event.setUseItemInHand(Event.Result.DENY)
        // Nobody means to walk over crops.
        if (!stepsOn) tell(event.player, key, town)
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun hanging(event: HangingPlaceEvent) { event.player?.let { protect(event, it, event.entity.location.block) } }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun unhanging(event: HangingBreakByEntityEvent) {
        val player = event.remover?.let(::behind)
        if (player != null) protect(event, player, event.entity.location.block)
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun standing(event: EntityPlaceEvent) {
        if (event.entity is ArmorStand || event.entity is EnderCrystal) event.player?.let { protect(event, it, event.entity.location.block) }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun dressing(event: PlayerArmorStandManipulateEvent) = protect(event, event.player, event.rightClicked.location.block)

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun framing(event: PlayerInteractEntityEvent) { if (event.rightClicked is Hanging) protect(event, event.player, event.rightClicked.location.block) }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun hitting(event: EntityDamageByEntityEvent) {
        if (event.entity !is Hanging && event.entity !is ArmorStand && event.entity !is EnderCrystal) return
        behind(event.damager)?.let { protect(event, it, event.entity.location.block) }
    }

    /** Who did it, also with an arrow. */
    private fun behind(entity: Entity): Player? = entity as? Player ?: (entity as? Projectile)?.shooter as? Player

    // What happens by itself.

    @EventHandler(ignoreCancelled = true)
    fun flowing(event: BlockFromToEvent) {
        // In the rest of the town it stays where it is, or a lake next to a house would run into it.
        if (crosses(event.block, event.toBlock) || isTownsOwn(event.toBlock)) event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun pushing(event: BlockPistonExtendEvent) {
        if ((event.blocks + event.block).any { crosses(it, it.getRelative(event.direction)) }) event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun pulling(event: BlockPistonRetractEvent) { if (event.blocks.any { crosses(it, it.getRelative(event.direction)) }) event.isCancelled = true }

    @EventHandler(ignoreCancelled = true)
    fun dispensing(event: BlockDispenseEvent) {
        val facing = (event.block.blockData as? Directional)?.facing ?: return
        if (crosses(event.block, event.block.getRelative(facing))) event.isCancelled = true
    }

    /** Grass may spread. Vines, mushrooms and fire may not. */
    @EventHandler(ignoreCancelled = true)
    fun spreading(event: BlockSpreadEvent) { if (event.newState.type != Material.GRASS_BLOCK && crosses(event.source, event.block)) event.isCancelled = true }

    @EventHandler(ignoreCancelled = true)
    fun growing(event: StructureGrowEvent) { event.blocks.removeIf { crosses(event.location.block, it.block) } }

    @EventHandler(ignoreCancelled = true)
    fun soaking(event: SpongeAbsorbEvent) { event.blocks.removeIf { crosses(event.block, it.block) } }

    /** Falling sand, endermen, sheep and trampled crops. In a yard that's for Lands to say. */
    @EventHandler(ignoreCancelled = true)
    fun changing(event: EntityChangeBlockEvent) {
        val entity = event.entity
        if (entity is Player) protect(event, entity, event.block)
        else if (isTownsOwn(event.block)) event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun stepping(event: EntityInteractEvent) { if (event.block.type == Material.FARMLAND && isTownsOwn(event.block)) event.isCancelled = true }

    /** In the snow the well and the farm would freeze. */
    @EventHandler(ignoreCancelled = true)
    fun freezing(event: BlockFormEvent) { if (event.newState.type == Material.ICE && isTownsOwn(event.block)) event.isCancelled = true }

    @EventHandler(ignoreCancelled = true)
    fun exploding(event: EntityExplodeEvent) { event.blockList().removeIf(::isTownsOwn) }

    @EventHandler(ignoreCancelled = true)
    fun exploding(event: BlockExplodeEvent) { event.blockList().removeIf(::isTownsOwn) }

    private fun isTownsOwn(block: Block): Boolean = town(block).let { it != null && yard(it, block) == null }

    // Where it is.

    /** Draws the edge of every yard with sparks that only [player] sees. */
    fun show(player: Player, town: Town, seconds: Int = 60) {
        val yards = Plot.entries.filter { it.isYard && it.stage <= town.stage }
        val left = AtomicInteger(seconds * 2)
        player.scheduler.runAtFixedRate(plugin, { task ->
            if (left.getAndDecrement() <= 0 || player.world.uid != town.world) return@runAtFixedRate task.cancel().let { }
            for (yard in yards) for ((x, z) in edge(yard)) {
                val at = Location(player.world, town.x + x, 0.0, town.z + z)
                // On Folia a yard on the far side can belong to someone else's thread for a moment.
                if (at.distanceSquared(player.location.also { it.y = 0.0 }) > FAR * FAR || !plugin.server.isOwnedByCurrentRegion(at)) continue
                val ground = player.world.getHighestBlockYAt(at.blockX, at.blockZ, HeightMap.MOTION_BLOCKING_NO_LEAVES)
                // Without the last one the game leaves out everything more than 32 blocks away.
                for (up in listOf(1.2, 2.2)) player.spawnParticle(Particle.HAPPY_VILLAGER, at.x, ground + up, at.z, 1, 0.0, 0.0, 0.0, 0.0, null, true)
            }
        }, null, 1, 10)
    }

    /** Points on the lines around it. The far lines are one further, because a block goes from its corner to the next. */
    private fun edge(plot: Plot): Set<Pair<Double, Double>> {
        val (x1, x2) = plot.area.x.first.toDouble() to plot.area.x.last + 1.0
        val (z1, z2) = plot.area.z.first.toDouble() to plot.area.z.last + 1.0
        return (0..plot.area.width).flatMap { listOf(x1 + it to z1, x1 + it to z2) }.toSet() + (0..plot.area.depth).flatMap { listOf(x1 to z1 + it, x2 to z1 + it) }
    }

    private companion object {
        const val FAR = 60.0
        val CHANGED_TAGS = listOf(Tag.FLOWER_POTS, Tag.CANDLES, Tag.CANDLE_CAKES, Tag.CAULDRONS, Tag.CAMPFIRES, Tag.ALL_SIGNS, Tag.BEEHIVES)
        val CHANGED_BY_CLICKING = setOf(
            Material.CAKE, Material.COMPOSTER, Material.SWEET_BERRY_BUSH, Material.CAVE_VINES, Material.CAVE_VINES_PLANT, Material.CHISELED_BOOKSHELF,
            Material.LECTERN, Material.JUKEBOX, Material.DECORATED_POT, Material.RESPAWN_ANCHOR, Material.TNT, Material.DRAGON_EGG,
            Material.COMPARATOR, Material.REPEATER, Material.NOTE_BLOCK, Material.DAYLIGHT_DETECTOR,
        )
        val ITEM_TAGS = listOf(Tag.ITEMS_AXES, Tag.ITEMS_SHOVELS, Tag.ITEMS_HOES)
        val CHANGE_BLOCKS = setOf(
            Material.SHEARS, Material.BONE_MEAL, Material.INK_SAC, Material.GLOW_INK_SAC, Material.HONEYCOMB, Material.FLINT_AND_STEEL,
            Material.FIRE_CHARGE, Material.BRUSH, Material.LEAD,
        )
    }
}
