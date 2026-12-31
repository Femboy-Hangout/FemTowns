package dev.femtowns.plugin.residents

import dev.femtowns.plugin.storage.Database
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Every place an explorer told someone about, so no town gives the same one twice and people can hear theirs again. Safe from any thread. */
class Tips(private val database: Database) {
    data class Tip(val id: Int, val town: Int, val player: UUID, val kind: String, val x: Int, val z: Int, val at: Long)

    private val all = ConcurrentHashMap<Int, Tip>()
    private val lastId = AtomicInteger()

    init {
        database.run { db ->
            db.createStatement().use { statement ->
                statement.executeQuery("SELECT id, town, player, kind, x, z, at FROM ft_tips").use { rows ->
                    while (rows.next()) Tip(rows.getInt(1), rows.getInt(2), rows.getObject(3, UUID::class.java), rows.getString(4), rows.getInt(5), rows.getInt(6), rows.getLong(7)).let { all[it.id] = it }
                }
            }
        }.join()
        lastId.set(all.keys.maxOrNull() ?: 0)
    }

    /** What this player heard last, in any town. */
    fun last(player: UUID): Tip? = all.values.filter { it.player == player }.maxByOrNull { it.at }

    fun isGiven(town: Int, x: Int, z: Int) = all.values.any { it.town == town && it.x == x && it.z == z }

    /** Null when this town gave that place to someone else a moment ago. */
    fun add(town: Int, player: UUID, kind: String, x: Int, z: Int, at: Long): CompletableFuture<Tip?> {
        val tip = synchronized(this) {
            if (isGiven(town, x, z)) return CompletableFuture.completedFuture(null)
            Tip(lastId.incrementAndGet(), town, player, kind, x, z, at).also { all[it.id] = it }
        }
        return database.run<Tip?> { db ->
            db.prepareStatement("INSERT INTO ft_tips (id, town, player, kind, x, z, at) VALUES (?, ?, ?, ?, ?, ?, ?)").use {
                it.setInt(1, tip.id); it.setInt(2, town); it.setObject(3, player); it.setString(4, kind); it.setInt(5, x); it.setInt(6, z); it.setLong(7, at)
                it.executeUpdate()
            }
            tip
        }.whenComplete { _, error -> if (error != null) all.remove(tip.id) }
    }

    /** It wasn't paid. */
    fun remove(tip: Tip): CompletableFuture<Void> {
        all.remove(tip.id)
        return database.run { db -> db.prepareStatement("DELETE FROM ft_tips WHERE id = ?").use { it.setInt(1, tip.id); it.executeUpdate() } }.thenAccept { }
    }
}
