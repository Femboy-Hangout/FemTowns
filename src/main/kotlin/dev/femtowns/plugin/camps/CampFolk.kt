package dev.femtowns.plugin.camps

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.buildings.Post
import dev.femtowns.plugin.residents.Mount
import dev.femtowns.plugin.residents.Stablehand
import dev.femtowns.plugin.workers.Worker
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
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * The villagers and horses of a camp. They aren't part of the generated camp: they're put there when a player gets
 * close, and from then on every visit checks that each of them is there exactly once. [workers] is who works in the town a camp
 * has become: null is someone who still has to hear what to do. [posts] is who works in its buildings, and null while those are being
 * built.
 */
class CampFolk(private val plugin: Plugin, private val camps: CampRegistry, private val isTown: (Int) -> Boolean, private val workers: (Int) -> List<Worker.Kind?>, private val posts: (Int) -> List<Post.Place>?) {
    private val campKey = NamespacedKey(plugin, "camp")
    private val roleKey = NamespacedKey(plugin, "role")
    private val mountKey = NamespacedKey(plugin, "mount")
    private val nextCheck = ConcurrentHashMap<Int, Long>()

    /** The camp this villager or horse belongs to, or null for any other entity. */
    fun campOf(entity: Entity): Int? = entity.persistentDataContainer.get(campKey, PersistentDataType.INTEGER)

    /** [LEADER], [TRADER], [INNKEEPER], a worker (see [placeOf]), a [Post] or a horse. Without a town the last two are just travellers. */
    fun roleOf(entity: Entity): String? = entity.persistentDataContainer.get(roleKey, PersistentDataType.STRING)

    /** From any thread, as often as you like: it looks at most once every ten seconds. */
    fun visit(camp: Camp, world: World) {
        val now = System.currentTimeMillis()
        var due = false
        nextCheck.compute(camp.id) { _, at -> if (at == null || now >= at) { due = true; now + CHECK_EVERY } else at }
        if (!due) return
        plugin.server.regionScheduler.run(plugin, world, camp.x shr 4, camp.z shr 4) { _ -> settle(camp.id, world) }
        atPosts(camp, world) { place, spot -> settle(camp.id, place, spot) }
    }

    /** On the region of each building where someone works, if it's loaded. */
    private fun atPosts(camp: Camp, world: World, then: (Post.Place, Location) -> Unit) {
        for (place in posts(camp.id).orEmpty()) {
            val at = place.post.spot()
            val front = place.post.front()
            val spot = Location(world, camp.x + at.first, place.level + 1.0, camp.z + at.second)
            spot.direction = org.bukkit.util.Vector(front.first.toDouble(), 0.0, front.second.toDouble())
            plugin.server.regionScheduler.run(plugin, spot) { _ -> if (isLoaded(spot)) then(place, spot) }
        }
    }

    /** Nobody is made before everyone who could be there already is loaded. */
    private fun isLoaded(spot: Location): Boolean {
        val world = spot.world
        for (x in (spot.blockX - LOOK shr 4)..(spot.blockX + LOOK shr 4)) for (z in (spot.blockZ - LOOK shr 4)..(spot.blockZ + LOOK shr 4)) {
            if (!world.isChunkLoaded(x, z) || !plugin.server.isOwnedByCurrentRegion(world, x, z)) return false
            if (!world.getChunkAt(x, z).isEntitiesLoaded) return false
        }
        return true
    }

    private fun near(spot: Location) = spot.world.getNearbyEntities(spot, LOOK.toDouble(), 24.0, LOOK.toDouble())

    /** Whoever works in a building is there once, or not at all when the town is gone. */
    private fun settle(id: Int, place: Post.Place, spot: Location) {
        // Something can have changed since this was planned, like the builders starting.
        if (place !in posts(id).orEmpty()) return
        val role = place.post.role
        val here = near(spot).filter { campOf(it) == id && roleOf(it) == role }
        val open = place.isOpen && camps.get(id)?.removed == false
        here.drop(if (open) 1 else 0).forEach(Entity::remove)
        if (!open) return
        if (place.mount != null) {
            // Last week's horse makes way for the new one.
            val now = here.firstOrNull()?.takeIf { it.persistentDataContainer.get(mountKey, PersistentDataType.STRING) == place.mount.write() }
            if (now == null) here.firstOrNull()?.remove()
            return keep(now, spot) { horse(spot.world, spot, id, role, place.mount) }
        }
        keep(here.firstOrNull(), spot) { villager(spot.world, spot, id, role) }
        (here.firstOrNull() as? Villager)?.let { dress(it, id, role) }
    }

    /** Without waiting: the camp just became a town, or a camp again. */
    fun visitNow(camp: Camp, world: World) {
        nextCheck.remove(camp.id)
        visit(camp, world)
    }

    private fun work(camp: Int, role: String): Worker.Kind? = placeOf(role)?.let { workers(camp).getOrNull(it - 1) }

    /** Null for a traveller, who has nothing over their head. */
    private fun name(camp: Int, role: String) = if (placeOf(role) != null) Messages.text(work(camp, role)?.label ?: "workers.nobody") else when (role) {
        LEADER -> Messages.text(if (isTown(camp)) "town.mayor-name" else "camps.leader-name")
        TRADER -> if (isTown(camp)) Messages.text("trader.name") else null
        Post.SMITH.role -> Messages.text("smith.name")
        Post.STABLEHAND.role -> Messages.text("stable.name")
        Post.GUARD.role -> Messages.text("guard.name")
        Post.EXPLORER.role -> Messages.text("explorer.name")
        else -> if (isTown(camp)) Messages.text("inn.name") else null
    }

    /** A camp that becomes a town, or the other way: the same villager gets a job, or loses it. */
    private fun dress(villager: Villager, camp: Int, role: String) {
        if (placeOf(role) != null) hold(villager, work(camp, role)?.tool)
        if (role == Post.GUARD.role) hold(villager, Material.IRON_SWORD)
        if (role == Post.EXPLORER.role) hold(villager, Material.COMPASS)
        val job = if (placeOf(role) != null) work(camp, role)?.job() ?: Villager.Profession.NITWIT else when (role) {
            LEADER -> Villager.Profession.CARTOGRAPHER
            TRADER -> if (isTown(camp)) Villager.Profession.LEATHERWORKER else Villager.Profession.NITWIT
            Post.SMITH.role -> Villager.Profession.TOOLSMITH
            Post.STABLEHAND.role -> Villager.Profession.SHEPHERD
            Post.GUARD.role -> Villager.Profession.WEAPONSMITH
            Post.EXPLORER.role -> Villager.Profession.FLETCHER
            else -> if (isTown(camp)) Villager.Profession.BUTCHER else Villager.Profession.NITWIT
        }
        if (villager.profession != job) villager.profession = job
        val name = name(camp, role)
        if (villager.customName() != name) villager.customName(name)
        if (villager.isCustomNameVisible != (name != null)) villager.isCustomNameVisible = name != null
    }

    /** So you see from far what they do. */
    private fun hold(villager: Villager, thing: Material?) {
        val tool = thing ?: Material.AIR
        if (villager.equipment.itemInMainHand.type == tool) return
        villager.equipment.setItemInMainHand(ItemStack(tool))
        villager.equipment.itemInMainHandDropChance = 0f
    }

    /** On the camp's region. Does nothing until all of its chunks and their entities are loaded, or it would make doubles. */
    private fun settle(id: Int, world: World) {
        val camp = camps.get(id)?.takeUnless { it.removed } ?: return
        if (!isLoaded(Location(world, camp.x.toDouble(), 0.0, camp.z.toDouble()))) return
        val y = camp.y ?: findFire(world, camp.x, camp.z) ?: return
        camps.setHeight(id, y)

        val present = HashMap<String, Entity>()
        for (entity in near(Location(world, camp.x + 0.5, y.toDouble(), camp.z + 0.5))) {
            if (campOf(entity) != id) continue
            val role = entity.persistentDataContainer.get(roleKey, PersistentDataType.STRING) ?: continue
            if (present.putIfAbsent(role, entity) != null) entity.remove()
        }
        val places = workers(id).size
        // The town was given up, so its workers left.
        for ((role, entity) in present) if ((placeOf(role) ?: 0) > places) entity.remove()
        for ((role, dx, dz) in VILLAGERS + WORKERS.take(places)) {
            val spot = Location(world, camp.x + dx + 0.5, y.toDouble(), camp.z + dz + 0.5)
            // Face the fire.
            spot.direction = org.bukkit.util.Vector(-dx.toDouble(), 0.0, -dz.toDouble())
            keep(present[role], spot) { villager(world, spot, id, role) }
            (present[role] as? Villager)?.let { dress(it, id, role) }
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
            // Above level 1 a villager never loses or changes its job.
            villager.villagerLevel = 2
            villager.setAdult()
            villager.ageLock = true
            dress(villager, camp, role)
        }
    }

    /** [mount] is one from the stable that's for sale. */
    private fun horse(world: World, spot: Location, camp: Int, role: String, mount: Mount? = null) {
        world.spawn(spot, Horse::class.java) { horse ->
            if (mount != null) {
                Stablehand.dress(horse, mount)
                horse.persistentDataContainer.set(mountKey, PersistentDataType.STRING, mount.write())
            }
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
        atPosts(camp, world) { _, spot -> near(spot).filter { campOf(it) == camp.id }.forEach(Entity::remove) }
        plugin.server.regionScheduler.run(plugin, world, camp.x shr 4, camp.z shr 4) { _ ->
            if (!world.isChunkLoaded(camp.x shr 4, camp.z shr 4)) return@run
            val middle = Location(world, camp.x + 0.5, (camp.y ?: return@run).toDouble(), camp.z + 0.5)
            near(middle).filter { campOf(it) == camp.id }.forEach(Entity::remove)
        }
    }

    companion object {
        const val LEADER = "leader"
        /** These two were saved in the villagers before they had a job, so the words have to stay. */
        const val TRADER = "traveller1"
        const val INNKEEPER = "traveller2"
        private const val WORKER = "worker"
        private const val MOST_HORSES = 2
        private const val CHECK_EVERY = 10_000L
        private const val LOOK = Camp.PROTECTED
        /** Role and place next to the fire. The camp is turned at random, so these have to be free on every side. */
        private val VILLAGERS = listOf(Triple(LEADER, 2, 0), Triple(TRADER, -2, 0), Triple(INNKEEPER, -1, 2))
        private val WORKERS = listOf(0 to -2, 2 to 2, -2 to -2, 2 to -2, -2 to 2).mapIndexed { i, (dx, dz) -> Triple("$WORKER${i + 1}", dx, dz) }

        /** Which of the town's workers this is, from 1. Null for everyone else. */
        fun placeOf(role: String): Int? = if (role.startsWith(WORKER)) role.removePrefix(WORKER).toIntOrNull() else null

        /** The height of the campfire. Its chunk has to be loaded. Null when the camp isn't there after all. */
        fun findFire(world: World, x: Int, z: Int): Int? =
            (world.maxHeight - 1 downTo world.minHeight).firstOrNull { y ->
                world.getType(x, y, z) == Material.CAMPFIRE && (world.getBlockData(x, y, z) as Campfire).isSignalFire
            }
    }
}
