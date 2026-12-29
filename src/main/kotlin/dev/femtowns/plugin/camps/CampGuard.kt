package dev.femtowns.plugin.camps

import dev.femtowns.plugin.Messages
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent
import org.bukkit.GameMode
import org.bukkit.block.Block
import org.bukkit.block.data.Directional
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockBurnEvent
import org.bukkit.event.block.BlockDispenseEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.block.BlockFertilizeEvent
import org.bukkit.event.block.BlockFromToEvent
import org.bukkit.event.block.BlockIgniteEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntityMountEvent
import org.bukkit.event.entity.EntityTargetLivingEntityEvent
import org.bukkit.event.entity.EntityTransformEvent
import org.bukkit.event.entity.VillagerCareerChangeEvent
import org.bukkit.event.player.PlayerBucketEmptyEvent
import org.bukkit.event.player.PlayerBucketFillEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.entity.PlayerLeashEntityEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.world.EntitiesLoadEvent
import org.bukkit.event.world.StructureGrowEvent
import org.bukkit.inventory.EquipmentSlot
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Before a camp is claimed nobody can change it, hurt its villagers or take its horses. Staff in creative can build. */
class CampGuard(private val camps: CampRegistry, private val folk: CampFolk) : Listener {
    private val lastTold = ConcurrentHashMap<UUID, ConcurrentHashMap<String, Long>>()

    private fun camp(block: Block) = camps.at(block.world.uid, block.x, block.z)

    private fun mayBuild(player: Player) = player.gameMode == GameMode.CREATIVE && player.hasPermission("femtowns.admin")

    private fun protect(event: Cancellable, block: Block, player: Player? = null) {
        if (camp(block) == null || player != null && mayBuild(player)) return
        event.isCancelled = true
        if (player != null) tell(player, "camps.protected")
    }

    /** The same message at most once a second, because holding a button sends many clicks and Bedrock can send one tap twice. */
    private fun tell(player: Player, message: String) {
        val now = System.currentTimeMillis()
        val told = lastTold.computeIfAbsent(player.uniqueId) { ConcurrentHashMap() }
        if (now - (told[message] ?: 0) < 1000) return
        told[message] = now
        player.sendMessage(Messages.chat(message))
    }

    @EventHandler fun quit(event: PlayerQuitEvent) { lastTold.remove(event.player.uniqueId) }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun breaking(event: BlockBreakEvent) = protect(event, event.block, event.player)

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun placing(event: BlockPlaceEvent) = protect(event, event.block, event.player)

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun emptying(event: PlayerBucketEmptyEvent) = protect(event, event.block, event.player)

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun filling(event: PlayerBucketFillEvent) = protect(event, event.block, event.player)

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun fertilizing(event: BlockFertilizeEvent) {
        if (event.blocks.any { camp(it.block) != null } && event.player?.let(::mayBuild) != true) event.isCancelled = true
    }

    /** Flint, axes, shovels and food on the fire. Everything that changes a block by clicking it with something. */
    @EventHandler(priority = EventPriority.LOW)
    fun using(event: PlayerInteractEvent) {
        val block = event.clickedBlock ?: return
        if (event.action == Action.LEFT_CLICK_BLOCK || camp(block) == null || mayBuild(event.player)) return
        event.setUseInteractedBlock(Event.Result.DENY)
        // Eating and drinking stay possible.
        if (event.item?.type?.isEdible != true) event.setUseItemInHand(Event.Result.DENY)
    }

    @EventHandler(ignoreCancelled = true)
    fun exploding(event: EntityExplodeEvent) { event.blockList().removeIf { camp(it) != null } }

    @EventHandler(ignoreCancelled = true)
    fun exploding(event: BlockExplodeEvent) { event.blockList().removeIf { camp(it) != null } }

    @EventHandler(ignoreCancelled = true)
    fun pushing(event: BlockPistonExtendEvent) {
        if (camp(event.block.getRelative(event.direction)) != null || event.blocks.any { camp(it) != null || camp(it.getRelative(event.direction)) != null }) event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun pulling(event: BlockPistonRetractEvent) {
        if (event.blocks.any { camp(it) != null || camp(it.getRelative(event.direction)) != null }) event.isCancelled = true
    }

    /** Only from outside, so water that generated next to a camp can still settle. */
    @EventHandler(ignoreCancelled = true)
    fun flowing(event: BlockFromToEvent) {
        if (camp(event.toBlock) != null && camp(event.block) == null) event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true) fun burning(event: BlockBurnEvent) = protect(event, event.block)

    @EventHandler(ignoreCancelled = true) fun igniting(event: BlockIgniteEvent) = protect(event, event.block)

    /** Endermen, falling sand, and a splash of water on the fire. */
    @EventHandler(ignoreCancelled = true) fun changing(event: EntityChangeBlockEvent) = protect(event, event.block)

    @EventHandler(ignoreCancelled = true)
    fun growing(event: StructureGrowEvent) { event.blocks.removeIf { camp(it.block) != null } }

    @EventHandler(ignoreCancelled = true)
    fun dispensing(event: BlockDispenseEvent) {
        val facing = (event.block.blockData as? Directional)?.facing ?: return
        protect(event, event.block.getRelative(facing))
    }

    // The villagers and horses.

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun hurting(event: EntityDamageEvent) {
        if (folk.campOf(event.entity) == null) return
        // /kill and the void still work.
        if (event.cause == EntityDamageEvent.DamageCause.KILL || event.cause == EntityDamageEvent.DamageCause.VOID) return
        event.isCancelled = true
    }

    /**
     * A tap on Bedrock can arrive as a hit, so that talks too. The damage event is no use here: the game doesn't send it
     * for someone who can't be hurt.
     */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    fun hitting(event: PrePlayerAttackEntityEvent) {
        if (folk.campOf(event.attacked) == null) return
        event.isCancelled = true
        talk(event.player, event.attacked)
    }

    /** No trading, feeding, naming, saddling or riding. */
    @EventHandler(priority = EventPriority.LOW)
    fun clicking(event: PlayerInteractEntityEvent) {
        if (folk.campOf(event.rightClicked) == null) return
        event.isCancelled = true
        if (event.hand == EquipmentSlot.HAND) talk(event.player, event.rightClicked)
    }

    private fun talk(player: Player, entity: Entity) =
        tell(player, if (folk.isLeader(entity)) "camps.leader-says" else "camps.traveller-says")

    @EventHandler(ignoreCancelled = true)
    fun leashing(event: PlayerLeashEntityEvent) { if (folk.campOf(event.entity) != null) event.isCancelled = true }

    /** Riding a horse, and putting a villager in a boat or minecart. */
    @EventHandler(ignoreCancelled = true)
    fun mounting(event: EntityMountEvent) {
        if (folk.campOf(event.mount) != null || folk.campOf(event.entity) != null) event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun targeting(event: EntityTargetLivingEntityEvent) { if (event.target?.let(folk::campOf) != null) event.isCancelled = true }

    @EventHandler(ignoreCancelled = true)
    fun transforming(event: EntityTransformEvent) { if (folk.campOf(event.entity) != null) event.isCancelled = true }

    @EventHandler(ignoreCancelled = true)
    fun changingJob(event: VillagerCareerChangeEvent) { if (folk.campOf(event.entity) != null) event.isCancelled = true }

    /** Those of a camp that staff removed while nobody was near. */
    @EventHandler
    fun loading(event: EntitiesLoadEvent) {
        for (entity in event.entities) if (camps.get(folk.campOf(entity) ?: continue)?.removed == true) entity.remove()
    }
}
