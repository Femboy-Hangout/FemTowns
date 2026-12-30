package dev.femtowns.plugin.lands

import me.angeschossen.lands.api.LandsIntegration
import me.angeschossen.lands.api.applicationframework.util.ULID
import me.angeschossen.lands.api.flags.type.Flags
import me.angeschossen.lands.api.flags.type.NaturalFlag
import me.angeschossen.lands.api.flags.type.RoleFlag
import me.angeschossen.lands.api.land.Land
import me.angeschossen.lands.api.land.enums.LandType
import me.angeschossen.lands.api.player.LandPlayer
import me.angeschossen.lands.api.role.system.SystemFlagStates
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.concurrent.CompletableFuture

/** Something Lands wouldn't do, in words staff can read. */
class LandsRefused(message: String) : RuntimeException(message)

/**
 * The only class that touches Lands. A town is an admin land (owned by nobody, so it uses no slots); its founder gets
 * in through system flags, not trust. Those flags aren't saved by Lands: call [giveAccess] again on every join.
 */
class LandsTowns(private val plugin: Plugin) {
    private val lands: LandsIntegration = LandsIntegration.of(plugin)

    /** Runs [action] once Lands has loaded its lands (right away when it already has). */
    fun whenLoaded(action: () -> Unit) = lands.onLoad(Runnable { action() })

    /** A land's name in Lands that's still free, or null when there's none. */
    fun freeName(founder: String): String? = LandNames.candidates(founder).firstOrNull { lands.getLandByName(it) == null }

    /** A claimed chunk that's in the way of a town with this [middle], or null when there's room. */
    fun inTheWay(world: World, middle: ChunkPos): ChunkPos? =
        TownArea.chunks(middle, TownArea.RADIUS + TownArea.MARGIN).firstOrNull { lands.getLandByUnloadedChunk(world, it.x, it.z) != null }

    /** Creates a protected town around [centre], or fails and leaves nothing behind. */
    fun create(founder: Player, centre: Location, title: String, name: String? = freeName(founder.name)): CompletableFuture<ULID> {
        val world = centre.world
        val middle = ChunkPos(centre.blockX shr 4, centre.blockZ shr 4)
        inTheWay(world, middle)?.let { return refused("chunk ${it.x}, ${it.z} is claimed or too close to a claim") }
        if (name == null) return refused("no free land name for ${founder.name}")

        // Lands wants a creator and makes them the owner, which uses up their slot. release() undoes that right away.
        val creator = lands.getLandPlayer(founder.uniqueId) ?: return refused("Lands hasn't loaded ${founder.name} yet")
        val editing = creator.getEditLand(false)
        return Land.of(name, null, LandType.ADMIN, centre, creator, false, false).thenCompose { created ->
            val land: Land = created ?: throw LandsRefused("Lands didn't create the land")
            CompletableFuture.runAsync({ release(land, creator, editing) }, Runnable::run)
                .thenCompose { claimAll(land, world, TownArea.chunks(middle)) }
                .thenApply {
                    land.setTitleMessage(title)
                    setNaturalFlags(land)
                    land.ulid
                }
                .handle { ulid, error -> ulid to error }
                .thenCompose { (ulid, error) ->
                    if (error == null) CompletableFuture.completedFuture(ulid)
                    else land.delete(null).handle { _, _ -> null }.thenCompose { CompletableFuture.failedFuture(error) }
                }
        }
    }

    /** Hands the land to [NOBODY] and takes the founder out of it, so it doesn't count for them anywhere. */
    private fun release(land: Land, founder: LandPlayer, editing: Land?) {
        land.setOwner(NOBODY)
        if (land.isTrusted(founder.uid)) land.untrustPlayer(founder.uid)
        // Otherwise their next /lands claim would try to change the town instead of their own land.
        if (founder.getEditLand(false)?.ulid == land.ulid) founder.setEditLand(editing)
        if (land.ownerUID == founder.uid || land.isTrusted(founder.uid)) throw LandsRefused("Lands kept ${founder.name} as owner of the town")
    }

    /** One chunk after the other: Lands wants each new chunk next to the land. */
    private fun claimAll(land: Land, world: World, chunks: List<ChunkPos>): CompletableFuture<Void> =
        chunks.fold(CompletableFuture.completedFuture<Void>(null)) { before, chunk ->
            before.thenCompose {
                if (land.hasChunk(world, chunk.x, chunk.z)) CompletableFuture.completedFuture<Void>(null)
                else land.claimChunk(null, world, chunk.x, chunk.z).thenAccept { claimed ->
                    if (claimed != true) throw LandsRefused("Lands refused chunk ${chunk.x}, ${chunk.z}")
                }
            }
        }

    private fun setNaturalFlags(land: Land) {
        val area = land.defaultArea
        fun set(flag: NaturalFlag, on: Boolean) {
            if (area.hasNaturalFlag(flag) != on) area.toggleNaturalFlag(flag)
        }
        for (flag in listOf(
            Flags.MONSTER_SPAWN, Flags.PHANTOM_SPAWN, Flags.ENTITY_GRIEFING, Flags.TNT_GRIEFING,
            Flags.PISTON_GRIEFING, Flags.FIRE_SPREAD, Flags.LAVAFLOW_ALLOW, Flags.WATERFLOW_ALLOW,
        )) set(flag, false)
        set(Flags.EXPIRATION_SHIELD, true)
    }

    /**
     * What's left of a town that was never finished, or nothing. The server can have stopped before we knew the id, so it
     * goes by name. Only a land that can't be anyone else's: a player can have one with the same name by now.
     */
    fun deleteLeftover(name: String, founder: UUID): CompletableFuture<Boolean> {
        val land = lands.getLandByName(name) ?: return CompletableFuture.completedFuture(false)
        if (land.landType != LandType.ADMIN || land.ownerUID != NOBODY && land.ownerUID != founder) return CompletableFuture.completedFuture(false)
        return land.delete(null)
    }

    fun setTitle(id: ULID, title: String) { lands.getLandByULID(id)?.setTitleMessage(title) }

    fun removeAccess(id: ULID, player: UUID) {
        val land = lands.getLandByULID(id) ?: return
        releaseAgain(land, player)
        land.removeSystemFlagStates(player)
    }

    /** After a crash, Lands can have forgotten part of [release]. Then they'd have all rights, and it would use one of their own slots. */
    private fun releaseAgain(land: Land, player: UUID) {
        if (land.ownerUID == player) land.setOwner(NOBODY)
        if (!land.isTrusted(player)) return
        land.untrustPlayer(player)
        lands.getLandPlayer(player)?.let { if (it.getEditLand(false)?.ulid == land.ulid) it.setEditLand(null) }
        plugin.logger.info("Lands still had $player as a member of ${land.name}. That's put right.")
    }

    /** False when Lands hasn't loaded the player yet: try again in a moment. [build] is off in towns until they have yards. */
    fun giveAccess(player: Player, id: ULID, build: Boolean): Boolean {
        val land = lands.getLandByULID(id) ?: return false
        val landPlayer = lands.getLandPlayer(player.uniqueId) ?: return false
        releaseAgain(land, player.uniqueId)
        land.setSystemFlagStates(landPlayer, SystemFlagStates(lands, if (build) VISIT + BUILD else VISIT))
        return true
    }

    fun exists(id: ULID): Boolean = lands.getLandByULID(id) != null

    fun delete(id: ULID, founder: UUID): CompletableFuture<Boolean> {
        val land = lands.getLandByULID(id) ?: return CompletableFuture.completedFuture(false)
        land.removeSystemFlagStates(founder)
        return land.delete(null)
    }

    fun describeTown(id: ULID): String {
        val land = lands.getLandByULID(id) ?: return "land=gone"
        return "land=${land.name} type=${land.landType} owner=${land.ownerUID} trusted=${land.trustedPlayers.size} chunks=${land.chunksAmount} upkeep=${land.upkeepCosts} " +
            "natural=${land.defaultArea.naturalFlags.map { it.name }.sorted()}"
    }

    /** What counts towards the player's own Lands limits. */
    fun describePlayer(player: Player): String {
        val landPlayer = lands.getLandPlayer(player.uniqueId) ?: return "player=not-loaded"
        val all = landPlayer.lands
        val owned = all.count { it.ownerUID == player.uniqueId }
        return "owned=$owned trusted=${all.size - owned} claimed=${landPlayer.chunksClaimed.size} edit=${landPlayer.getEditLand(false)?.name}"
    }

    fun ownerOfChunk(world: World, chunk: ChunkPos): String = lands.getLandByUnloadedChunk(world, chunk.x, chunk.z)?.name ?: "nobody"

    private fun <T> refused(why: String): CompletableFuture<T> = CompletableFuture.failedFuture(LandsRefused(why))

    private companion object {
        /** Owns every town in Lands. Not a real player, so no one's limits or expiry apply. Never change it. */
        val NOBODY: UUID = UUID.nameUUIDFromBytes("FemTowns:nobody".toByteArray())

        val VISIT: Set<RoleFlag> = setOf(
            Flags.LAND_ENTER, Flags.INTERACT_GENERAL, Flags.INTERACT_MECHANISM, Flags.INTERACT_CONTAINER, Flags.INTERACT_DOOR,
            Flags.INTERACT_TRAPDOOR, Flags.INTERACT_VILLAGER, Flags.ITEM_PICKUP, Flags.ENDER_PEARL, Flags.VEHICLE_USE, Flags.ATTACK_MONSTER,
        )
        val BUILD: Set<RoleFlag> = setOf(Flags.BLOCK_PLACE, Flags.BLOCK_BREAK, Flags.PLANT, Flags.HARVEST, Flags.SHEAR)
    }
}
