package dev.femtowns.plugin.towns

import dev.femtowns.plugin.storage.Database
import java.sql.Connection
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Every town, in memory and in the database. Safe from any thread. The database always goes first: what's in memory
 * has been saved. A town whose world is gone stays in the database, but [worldExists] keeps it out of everything.
 */
class TownRegistry(private val database: Database, private val worldExists: (UUID) -> Boolean) {
    /** Someone who gave up a town, or who staff let claim without waiting. */
    private data class Past(val leftAt: Long? = null, val allowed: Boolean = false)

    private val byId = ConcurrentHashMap<Int, Town>()
    private val byCamp = ConcurrentHashMap<Int, Int>()
    private val past = ConcurrentHashMap<UUID, Past>()
    private val lastId = AtomicInteger()
    /** Two players asking for the last free town, the same name or the same camp get their answer one after the other. */
    private val claiming = Any()

    init {
        database.run { db ->
            val helpers = HashMap<Int, MutableList<Town.Helper>>()
            db.createStatement().use { statement ->
                statement.executeQuery("SELECT town, player, name, accepted FROM ft_helpers ORDER BY at").use { rows ->
                    while (rows.next()) helpers.getOrPut(rows.getInt(1), ::ArrayList) += Town.Helper(rows.getObject(2, UUID::class.java), rows.getString(3), rows.getBoolean(4))
                }
                statement.executeQuery("SELECT * FROM ft_towns").use { rows ->
                    while (rows.next()) {
                        val id = rows.getInt("id")
                        lastId.accumulateAndGet(id, ::maxOf)
                        val state = Town.State.valueOf(rows.getString("state"))
                        if (state == Town.State.GONE) continue
                        remember(Town(
                            id = id, camp = rows.getInt("camp"), world = rows.getObject("world", UUID::class.java), x = rows.getInt("x"), z = rows.getInt("z"),
                            founder = rows.getObject("founder", UUID::class.java), founderName = rows.getString("founder_name"), name = rows.getString("name"),
                            landName = rows.getString("land_name"), land = rows.getString("land"), state = state, stage = rows.getInt("stage"),
                            paid = rows.getInt("paid"), claimedAt = rows.getLong("claimed_at"), renamedAt = rows.getLong("renamed_at").takeUnless { rows.wasNull() },
                            seenAt = rows.getLong("seen_at"), helpers = helpers[id].orEmpty(),
                        ))
                    }
                }
                statement.executeQuery("SELECT player, left_at, allowed FROM ft_players").use { rows ->
                    while (rows.next()) {
                        val player = rows.getObject(1, UUID::class.java)
                        past[player] = Past(rows.getLong(2).takeUnless { rows.wasNull() }, rows.getBoolean(3))
                    }
                }
            }
        }.join()
    }

    private fun remember(town: Town) {
        byId[town.id] = town
        byCamp[town.camp] = town.id
    }

    private fun forget(town: Town) {
        byId.remove(town.id)
        byCamp.remove(town.camp, town.id)
    }

    /** Also towns that are only half bought or half gone, so nobody can start on them twice. */
    fun unfinished(): List<Town> = byId.values.filter { it.state != Town.State.ACTIVE && worldExists(it.world) }

    fun all(): List<Town> = byId.values.filter { it.state == Town.State.ACTIVE && worldExists(it.world) }.sortedBy { it.id }

    /** Null when it's gone, or not completely bought yet. */
    fun get(id: Int): Town? = byId[id]?.takeIf { it.state == Town.State.ACTIVE && worldExists(it.world) }

    /** The town a camp has become. Also while it's being bought. */
    fun atCamp(camp: Int): Town? = byCamp[camp]?.let(byId::get)

    fun foundedBy(player: UUID) = all().filter { it.isFounder(player) }
    fun helpedBy(player: UUID) = all().filter { it.isHelper(player) }
    fun invitesOf(player: UUID) = all().filter { it.isInvited(player) }

    fun byName(name: String): Town? = all().firstOrNull { TownNames.key(it.name) == TownNames.key(name) }

    fun leftAt(player: UUID): Long? = past[player]?.leftAt
    fun isAllowed(player: UUID): Boolean = past[player]?.allowed == true

    enum class Refused { TAKEN, FULL, HAS_TOWN, NAME_TAKEN }

    /** Everything that can't be true twice, checked and kept in one go. The town is reserved from then on. */
    fun reserve(most: Int, perPlayer: Int, camp: Int, world: UUID, x: Int, z: Int, founder: UUID, founderName: String, name: String, landName: String): Pair<Town?, Refused?> =
        synchronized(claiming) {
            val towns = byId.values.filter { worldExists(it.world) }
            val refused = when {
                byCamp.containsKey(camp) -> Refused.TAKEN
                towns.count { it.founder == founder } >= perPlayer -> Refused.HAS_TOWN
                towns.size >= most -> Refused.FULL
                towns.any { TownNames.key(it.name) == TownNames.key(name) } -> Refused.NAME_TAKEN
                else -> null
            }
            if (refused != null) return null to refused
            Town(lastId.incrementAndGet(), camp, world, x, z, founder, founderName, name, landName, claimedAt = System.currentTimeMillis(), seenAt = System.currentTimeMillis())
                .also(::remember) to null
        }

    /** Writes down a reserved town. When that fails it's a camp again. */
    fun begin(town: Town): CompletableFuture<Void> = database.run { db ->
        db.prepareStatement(
            "INSERT INTO ft_towns (id, camp, world, x, z, founder, founder_name, name, land_name, state, stage, paid, claimed_at, seen_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        ).use {
            it.setInt(1, town.id); it.setInt(2, town.camp); it.setObject(3, town.world); it.setInt(4, town.x); it.setInt(5, town.z)
            it.setObject(6, town.founder); it.setString(7, town.founderName); it.setString(8, town.name); it.setString(9, town.landName)
            it.setString(10, town.state.name); it.setInt(11, town.stage); it.setInt(12, town.paid); it.setLong(13, town.claimedAt); it.setLong(14, town.seenAt)
            it.executeUpdate()
        }
    }.whenComplete { _, error -> if (error != null) forget(town) }.thenAccept { }

    /**
     * Saves what [edit] makes of a town, then uses it. The answer is null when there was nothing to change. Runs in order
     * with everything else that's saved, so two changes never undo each other.
     */
    fun change(id: Int, log: Pair<String, String>? = null, edit: (Town) -> Town?): CompletableFuture<Town?> {
        var old: Town? = null
        return database.run { db ->
            val before = byId[id] ?: return@run null
            val after = edit(before)?.takeIf { it != before } ?: return@run null
            old = before
            db.prepareStatement("UPDATE ft_towns SET founder = ?, founder_name = ?, name = ?, land_name = ?, land = ?, state = ?, stage = ?, paid = ?, renamed_at = ?, seen_at = ? WHERE id = ?").use {
                it.setObject(1, after.founder); it.setString(2, after.founderName); it.setString(3, after.name); it.setString(4, after.landName)
                it.setString(5, after.land); it.setString(6, after.state.name); it.setInt(7, after.stage); it.setInt(8, after.paid)
                it.setObject(9, after.renamedAt); it.setLong(10, after.seenAt); it.setInt(11, id)
                it.executeUpdate()
            }
            if (after.helpers != before.helpers) saveHelpers(db, after)
            if (log != null) log(db, log.first, log.second)
            // Before the next job on this thread, or that one would start from the old town. Undone below if saving fails after all.
            if (after.state == Town.State.GONE) forget(before) else remember(after)
            after
        }.whenComplete { _, error -> if (error != null) old?.let(::remember) }
    }

    private fun saveHelpers(db: Connection, town: Town) {
        db.prepareStatement("DELETE FROM ft_helpers WHERE town = ?").use { it.setInt(1, town.id); it.executeUpdate() }
        db.prepareStatement("INSERT INTO ft_helpers (town, player, name, accepted, at) VALUES (?, ?, ?, ?, ?)").use {
            town.helpers.forEachIndexed { i, helper ->
                it.setInt(1, town.id); it.setObject(2, helper.player); it.setString(3, helper.name); it.setBoolean(4, helper.accepted); it.setInt(5, i)
                it.executeUpdate()
            }
        }
    }

    /** False when another town has that name by now. Runs on the database thread, one after the other. */
    fun rename(id: Int, name: String, now: Long?, log: Pair<String, String>? = null): CompletableFuture<Town?> = change(id, log) { town ->
        synchronized(claiming) {
            if (byId.values.any { it.id != id && worldExists(it.world) && TownNames.key(it.name) == TownNames.key(name) }) null
            else town.copy(name = name, renamedAt = now ?: town.renamedAt)
        }
    }

    /** From now on they have to wait before they can claim again. */
    fun left(player: UUID, at: Long) = remember(player) { Past(leftAt = at) }

    fun allow(player: UUID): CompletableFuture<Void> = remember(player) { it.copy(allowed = true) }

    /** What staff allowed is for one town. */
    fun usedAllowance(player: UUID) { if (isAllowed(player)) remember(player) { it.copy(allowed = false) } }

    private fun remember(player: UUID, edit: (Past) -> Past): CompletableFuture<Void> {
        val now = past.compute(player) { _, old -> edit(old ?: Past()) }!!
        return database.run { db ->
            db.prepareStatement("MERGE INTO ft_players (player, left_at, allowed) KEY (player) VALUES (?, ?, ?)").use {
                it.setObject(1, player); it.setObject(2, now.leftAt); it.setBoolean(3, now.allowed); it.executeUpdate()
            }
        }.thenAccept { }
    }

    /** For setting prices later. Doesn't say who it was. */
    fun saveStats(playtimeHours: Int, balance: Long, price: Int): CompletableFuture<Void> = database.run { db ->
        db.prepareStatement("INSERT INTO ft_stats (at, what, playtime_hours, balance, price) VALUES (?, 'claim', ?, ?, ?)").use {
            it.setLong(1, System.currentTimeMillis()); it.setInt(2, playtimeHours); it.setLong(3, balance); it.setInt(4, price); it.executeUpdate()
        }
    }.thenAccept { }

    fun log(who: String, what: String) = database.run { db -> log(db, who, what) }

    private fun log(db: Connection, who: String, what: String) {
        db.prepareStatement("INSERT INTO ft_staff_log (at, who, what) VALUES (?, ?, ?)").use {
            it.setLong(1, System.currentTimeMillis()); it.setString(2, who); it.setString(3, what.take(500)); it.executeUpdate()
        }
    }
}
