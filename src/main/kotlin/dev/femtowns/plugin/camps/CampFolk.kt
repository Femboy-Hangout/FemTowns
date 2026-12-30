package dev.femtowns.plugin.camps

import dev.femtowns.plugin.Messages
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.attribute.Attribute
import org.bukkit.block.data.type.Campfire
import org.bukkit.entity.AbstractHorse
import org.bukkit.entity.Entity
import org.bukkit.entity.Horse
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Villager
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * The villagers and horses of a camp. They aren't part of the generated camp: they're put there when a player gets
 * close, and from then on every visit checks that each of them is there exactly once.
 */
class CampFolk(private val plugin: Plugin, private val camps: CampRegistry, private val isTown: (Int) -> Boolean) {
    private val campKey = NamespacedKey(plugin, "camp")
    private val roleKey = NamespacedKey(plugin, "role")
    private val nextCheck = ConcurrentHashMap<Int, Long>()

    /** The camp this villager or horse belongs to, or null for any other entity. */
    fun campOf(entity: Entity): Int? = entity.persistentDataContainer.get(campKey, PersistentDataType.INTEGER)

    fun isLeader(entity: Entity) = entity.persistentDataContainer.get(roleKey, PersistentDataType.STRING) == LEADER

    /** From any thread, as often as you like: it looks at most once every ten seconds. */
    fun visit(camp: Camp, world: World) {
        val now = System.currentTimeMillis()
        var due = false
        nextCheck.compute(camp.id) { _, at -> if (at == null || now >= at) { due = true; now + CHECK_EVERY } else at }
        if (due) plugin.server.regionScheduler.run(plugin, world, camp.x shr 4, camp.z shr 4) { _ -> settle(camp.id, world) }
    }

    /** Without waiting: the camp just became a town, or a camp again. */
    fun visitNow(camp: Camp, world: World) {
        nextCheck.remove(camp.id)
        visit(camp, world)
    }

    private fun leaderName(camp: Int) = Messages.text(if (isTown(camp)) "town.mayor-name" else "camps.leader-name")

    /** On the camp's region. Does nothing until all of its chunks and their entities are loaded, or it would make doubles. */
    private fun settle(id: Int, world: World) {
        val camp = camps.get(id)?.takeUnless { it.removed } ?: return
        for (x in (camp.x - LOOK shr 4)..(camp.x + LOOK shr 4)) for (z in (camp.z - LOOK shr 4)..(camp.z + LOOK shr 4)) {
            if (!world.isChunkLoaded(x, z) || !plugin.server.isOwnedByCurrentRegion(world, x, z)) return
            if (!world.getChunkAt(x, z).isEntitiesLoaded) return
        }
        val y = camp.y ?: findFire(world, camp.x, camp.z) ?: return
        camps.setHeight(id, y)

        val present = HashMap<String, Entity>()
        for (entity in world.getNearbyEntities(Location(world, camp.x + 0.5, y.toDouble(), camp.z + 0.5), LOOK.toDouble(), 24.0, LOOK.toDouble())) {
            if (campOf(entity) != id) continue
            val role = entity.persistentDataContainer.get(roleKey, PersistentDataType.STRING) ?: continue
            if (present.putIfAbsent(role, entity) != null) entity.remove()
        }
        for ((role, dx, dz) in VILLAGERS) {
            val spot = Location(world, camp.x + dx + 0.5, y.toDouble(), camp.z + dz + 0.5)
            // Face the fire.
            spot.direction = org.bukkit.util.Vector(-dx.toDouble(), 0.0, -dz.toDouble())
            keep(present[role], spot) { villager(world, spot, id, role) }
            if (role == LEADER) present[role]?.let { leader -> leaderName(id).let { if (leader.customName() != it) leader.customName(it) } }
        }
        // The same camp always has the same number of horses.
        val horses = Random(camp.x * 31L + camp.z).nextInt(MOST_HORSES + 1)
        if ((1..horses).all { "horse$it" in present }) return
        val spots = horseSpots(world, camp, y)
        for (number in 1..horses) if ("horse$number" !in present) spots.getOrNull(number - 1)?.let { horse(world, it, id, "horse$number") }
    }

    /** Water or a crowd can push them. Far enough and they go back to their spot. */
    private fun keep(entity: Entity?, spot: Location, make: () -> Unit) {
        if (entity == null) make() else if (entity.location.distanceSquared(spot) > 9) entity.teleportAsync(spot)
    }

    private fun villager(world: World, spot: Location, camp: Int, role: String) {
        world.spawn(spot, Villager::class.java) { villager ->
            prepare(villager, camp, role)
            villager.villagerType = look(world.getBiome(spot).key.key)
            villager.profession = if (role == LEADER) Villager.Profession.CARTOGRAPHER else Villager.Profession.NITWIT
            // Above level 1 a villager never loses or changes its job.
            villager.villagerLevel = 2
            villager.setAdult()
            villager.ageLock = true
            if (role == LEADER) {
                villager.customName(leaderName(camp))
                villager.isCustomNameVisible = true
            }
        }
    }

    private fun horse(world: World, spot: Location, camp: Int, role: String) {
        world.spawn(spot, Horse::class.java) { horse ->
            prepare(horse, camp, role)
            horse.setAdult()
            horse.ageLock = true
            // Tame, so nobody can break it in. Nobody owns it.
            (horse as AbstractHorse).isTamed = true
        }
    }

    private fun prepare(entity: LivingEntity, camp: Int, role: String) {
        entity.persistentDataContainer.set(campKey, PersistentDataType.INTEGER, camp)
        entity.persistentDataContainer.set(roleKey, PersistentDataType.STRING, role)
        entity.isPersistent = true
        entity.removeWhenFarAway = false
        entity.isInvulnerable = true
        entity.canPickupItems = false
        // They look around but stay where they are.
        entity.getAttribute(Attribute.MOVEMENT_SPEED)?.baseValue = 0.0
        entity.getAttribute(Attribute.KNOCKBACK_RESISTANCE)?.baseValue = 1.0
    }

    private fun look(biome: String): Villager.Type = when {
        "desert" in biome || "badlands" in biome -> Villager.Type.DESERT
        "savanna" in biome -> Villager.Type.SAVANNA
        "snow" in biome || "ice" in biome || "frozen" in biome -> Villager.Type.SNOW
        "taiga" in biome -> Villager.Type.TAIGA
        else -> Villager.Type.PLAINS
    }

    /** Next to the hay of the hitching post, which is on another side in every turned camp. */
    private fun horseSpots(world: World, camp: Camp, y: Int): List<Location> {
        for (x in camp.x - Camp.HALF..camp.x + Camp.HALF) for (z in camp.z - Camp.HALF..camp.z + Camp.HALF) {
            if (world.getType(x, y, z) != Material.HAY_BLOCK) continue
            return listOf(-2 to 0, 2 to 0, 0 to -2, 0 to 2)
                .map { (dx, dz) -> Location(world, x + dx + 0.5, y.toDouble(), z + dz + 0.5) }
                .filter { spot ->
                    camp.covers(spot.blockX, spot.blockZ) && (0..1).all { up -> world.getType(spot.blockX, y + up, spot.blockZ).isAir } &&
                        world.getType(spot.blockX, y - 1, spot.blockZ).isSolid
                }
        }
        return emptyList()
    }

    /** Everyone who belongs to this camp and is loaded goes. The rest go when their chunk loads, see [CampGuard]. */
    fun sendAway(camp: Camp, world: World) {
        plugin.server.regionScheduler.run(plugin, world, camp.x shr 4, camp.z shr 4) { _ ->
            if (!world.isChunkLoaded(camp.x shr 4, camp.z shr 4)) return@run
            val middle = Location(world, camp.x + 0.5, (camp.y ?: return@run).toDouble(), camp.z + 0.5)
            world.getNearbyEntities(middle, LOOK.toDouble(), 24.0, LOOK.toDouble()).filter { campOf(it) == camp.id }.forEach(Entity::remove)
        }
    }

    companion object {
        const val LEADER = "leader"
        private const val MOST_HORSES = 2
        private const val CHECK_EVERY = 10_000L
        private const val LOOK = Camp.PROTECTED
        /** Role and place next to the fire. The camp is turned at random, so these have to be free on every side. */
        private val VILLAGERS = listOf(Triple(LEADER, 2, 0), Triple("traveller1", -2, 0), Triple("traveller2", -1, 2))

        /** The height of the campfire. Its chunk has to be loaded. Null when the camp isn't there after all. */
        fun findFire(world: World, x: Int, z: Int): Int? =
            (world.maxHeight - 1 downTo world.minHeight).firstOrNull { y ->
                world.getType(x, y, z) == Material.CAMPFIRE && (world.getBlockData(x, y, z) as Campfire).isSignalFire
            }
    }
}
