package dev.femtowns.plugin.camps

import dev.femtowns.plugin.storage.Database
import java.sql.Connection
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Every camp the server knows, in memory and in the database. Safe from any thread. Camps of a world that's been replaced stay in the database but never match the new one.
 */
class CampRegistry(private val database: Database, private val failed: (Throwable) -> Unit) {
    private data class Spot(val world: UUID, val x: Int, val z: Int)

    private val byId = ConcurrentHashMap<Int, Camp>()
    private val bySpot = ConcurrentHashMap<Spot, Int>()
    /** The camp whose protected ground touches a chunk. Asked for every block that changes, so it has to be quick. */
    private val byChunk = ConcurrentHashMap<Spot, Int>()
    private val lastId = AtomicInteger()

    init {
        database.run { db ->
            db.createStatement().use { statement ->
                statement.executeQuery("SELECT id, world, x, y, z, found_by, removed FROM ft_camps").use { rows ->
                    while (rows.next()) index(Camp(
                        id = rows.getInt("id"),
                        world = rows.getObject("world", UUID::class.java),
                        x = rows.getInt("x"),
                        z = rows.getInt("z"),
                        y = rows.getInt("y").takeUnless { rows.wasNull() },
                        foundBy = rows.getObject("found_by", UUID::class.java),
                        removed = rows.getBoolean("removed"),
                    ))
                }
            }
        }.join()
        lastId.set(byId.keys.maxOrNull() ?: 0)
    }

    private fun index(camp: Camp) {
        byId[camp.id] = camp
        bySpot[Spot(camp.world, camp.x, camp.z)] = camp.id
        for (x in (camp.x - Camp.PROTECTED shr 4)..(camp.x + Camp.PROTECTED shr 4)) {
            for (z in (camp.z - Camp.PROTECTED shr 4)..(camp.z + Camp.PROTECTED shr 4)) byChunk[Spot(camp.world, x, z)] = camp.id
        }
    }

    /** Notes a camp. The same one can be noted many times, because it's told about once per chunk. */
    fun note(world: UUID, x: Int, z: Int): Camp {
        var made: Camp? = null
        val id = bySpot.computeIfAbsent(Spot(world, x, z)) { lastId.incrementAndGet().also { made = Camp(it, world, x, z) } }
        val camp = made ?: return byId[id] ?: Camp(id, world, x, z)
        index(camp)
        save { db ->
            db.prepareStatement("INSERT INTO ft_camps (id, world, x, z, made_at) VALUES (?, ?, ?, ?, ?)").use {
                it.setInt(1, camp.id); it.setObject(2, world); it.setInt(3, x); it.setInt(4, z); it.setLong(5, System.currentTimeMillis())
                it.executeUpdate()
            }
        }
        return camp
    }

    /** Also true for a camp staff removed. */
    fun isKnown(world: UUID, x: Int, z: Int) = bySpot.containsKey(Spot(world, x, z))

    /** The camp with this number, also when staff removed it. */
    fun get(id: Int): Camp? = byId[id]

    /** Every camp in [world] that's still there. */
    fun inWorld(world: UUID): List<Camp> = byId.values.filter { it.world == world && !it.removed }.sortedBy { it.id }

    /** The camp whose protected ground this block is on. */
    fun at(world: UUID, x: Int, z: Int): Camp? {
        val camp = byChunk[Spot(world, x shr 4, z shr 4)]?.let(byId::get) ?: return null
        return camp.takeIf { !it.removed && it.covers(x, z) }
    }

    fun setHeight(id: Int, y: Int) {
        if (change(id) { if (it.y == y) null else it.copy(y = y) } == null) return
        save { db -> db.prepareStatement("UPDATE ft_camps SET y = ? WHERE id = ?").use { it.setInt(1, y); it.setInt(2, id); it.executeUpdate() } }
    }

    /** True for the one player who found it first, also when two arrive together. */
    fun found(id: Int, player: UUID): Boolean {
        change(id) { if (it.foundBy != null || it.removed) null else it.copy(foundBy = player) } ?: return false
        save { db ->
            db.prepareStatement("UPDATE ft_camps SET found_by = ?, found_at = ? WHERE id = ?").use {
                it.setObject(1, player); it.setLong(2, System.currentTimeMillis()); it.setInt(3, id); it.executeUpdate()
            }
        }
        return true
    }

    /** False when it was already gone. */
    fun remove(id: Int): Boolean {
        change(id) { if (it.removed) null else it.copy(removed = true) } ?: return false
        save { db -> db.prepareStatement("UPDATE ft_camps SET removed = TRUE WHERE id = ?").use { it.setInt(1, id); it.executeUpdate() } }
        return true
    }

    /** Staff changes, so someone can look back at who did what. */
    fun log(who: String, what: String) = save { db ->
        db.prepareStatement("INSERT INTO ft_staff_log (at, who, what) VALUES (?, ?, ?)").use {
            it.setLong(1, System.currentTimeMillis()); it.setString(2, who); it.setString(3, what); it.executeUpdate()
        }
    }

    /** Null when [edit] had nothing to change. */
    private fun change(id: Int, edit: (Camp) -> Camp?): Camp? {
        var changed: Camp? = null
        byId.computeIfPresent(id) { _, camp -> edit(camp)?.also { changed = it } ?: camp }
        return changed
    }

    private fun save(job: (Connection) -> Unit) {
        database.run(job).whenComplete { _, error -> if (error != null) failed(error) }
    }
}
