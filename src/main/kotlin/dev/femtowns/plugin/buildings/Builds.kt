package dev.femtowns.plugin.buildings

import dev.femtowns.plugin.Settings
import dev.femtowns.plugin.storage.Database
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * What stands around a camp. It belongs to the camp and not to the town, because the buildings stay when a town is given
 * up, and afterwards the ground can't tell how high they should be. [spent] is all the money the stages cost so far.
 */
data class Build(
    val camp: Int,
    val stage: Int = 1,
    val spent: Int = 0,
    val land: Land? = null,
    val colour: String = FIRST_COLOUR,
    val levels: Map<Plot, Int> = emptyMap(),
    /** The town was given up and its yards get cleared. */
    val clearing: Clearing? = null,
) {
    /** [by] can still change their mind until [at]. [tell] are the helpers who haven't heard about it yet. */
    data class Clearing(val at: Long, val by: UUID, val tell: Set<UUID> = emptySet())

    /** Someone who takes over a camp with houses pays what they cost, so giving a town to a friend is never cheaper. */
    fun claimPrice(normal: Settings.Claim) = if (stage > 1) normal.copy(money = maxOf(normal.money, spent)) else normal

    companion object {
        const val FIRST_COLOUR = "light_blue"
    }
}

/** Safe from any thread. The database goes first, like with towns. */
class BuildRegistry(private val database: Database) {
    private val byCamp = ConcurrentHashMap<Int, Build>()
    private val copied = ConcurrentHashMap<Int, Set<Plot>>()
    private val marked = ConcurrentHashMap<Int, Set<Plot>>()

    init {
        database.run { db ->
            db.createStatement().use { statement ->
                statement.executeQuery("SELECT camp, stage, spent, land, colour, levels, clear_at, clear_by, clear_tell FROM ft_builds").use { rows ->
                    while (rows.next()) {
                        val build = Build(rows.getInt(1), rows.getInt(2), rows.getInt(3), rows.getString(4)?.let(Land::valueOf), rows.getString(5),
                            Pairs.read(rows.getString(6)).mapKeys { Plot.valueOf(it.key) },
                            rows.getLong(7).takeUnless { rows.wasNull() }?.let { Build.Clearing(it, rows.getObject(8, UUID::class.java), rows.getString(9).split(';').filter(String::isNotEmpty).mapTo(HashSet(), UUID::fromString)) })
                        byCamp[build.camp] = build
                    }
                }
            }
            db.createStatement().use { statement ->
                statement.executeQuery("SELECT camp, plot, marked FROM ft_yards").use { rows ->
                    while (rows.next()) {
                        val yard = setOf(Plot.valueOf(rows.getString(2)))
                        copied.merge(rows.getInt(1), yard) { a, b -> a + b }
                        if (rows.getBoolean(3)) marked.merge(rows.getInt(1), yard) { a, b -> a + b }
                    }
                }
            }
        }.join()
    }

    /** Camps whose yards still have to be cleared. */
    fun clearing(): List<Build> = byCamp.values.filter { it.clearing != null }

    /** Which yards of this camp have a copy of their ground. */
    fun copies(camp: Int): Set<Plot> = copied[camp].orEmpty()

    /** Which yards of this camp got their posts and sign, also when someone took them away since. */
    fun marked(camp: Int): Set<Plot> = marked[camp].orEmpty()

    fun saveMarked(camp: Int, plot: Plot): CompletableFuture<Unit> = database.run { db ->
        db.prepareStatement("UPDATE ft_yards SET marked = TRUE WHERE camp = ? AND plot = ?").use { it.setInt(1, camp); it.setString(2, plot.name); it.executeUpdate() }
    }.thenAccept { marked.merge(camp, setOf(plot)) { a, b -> a + b } }.thenApply { }

    /** The yards are cleared, so the next founder needs new posts. */
    fun forgetMarked(camp: Int): CompletableFuture<Unit> = database.run { db ->
        db.prepareStatement("UPDATE ft_yards SET marked = FALSE WHERE camp = ?").use { it.setInt(1, camp); it.executeUpdate() }
    }.thenAccept { marked.remove(camp) }.thenApply { }

    /** The first copy counts: later there can be something built there. */
    fun saveGround(camp: Int, plot: Plot, ground: () -> ByteArray): CompletableFuture<Unit> = database.run { db ->
        if (plot in copies(camp)) return@run
        db.prepareStatement("INSERT INTO ft_yards (camp, plot, ground) VALUES (?, ?, ?)").use { it.setInt(1, camp); it.setString(2, plot.name); it.setBytes(3, ground()); it.executeUpdate() }
    }.thenAccept { copied.merge(camp, setOf(plot)) { a, b -> a + b } }.thenApply { }

    /** Nobody can build in it until there's a new copy. Closed right away, and then in the database. */
    fun closeYard(camp: Int, plot: Plot): CompletableFuture<Unit> {
        copied.computeIfPresent(camp) { _, yards -> yards - plot }
        marked.computeIfPresent(camp) { _, yards -> yards - plot }
        return database.run { db ->
            db.prepareStatement("DELETE FROM ft_yards WHERE camp = ? AND plot = ?").use { it.setInt(1, camp); it.setString(2, plot.name); it.executeUpdate() }
        }.thenApply { }
    }

    fun ground(camp: Int, plot: Plot): CompletableFuture<ByteArray?> = database.run { db ->
        db.prepareStatement("SELECT ground FROM ft_yards WHERE camp = ? AND plot = ?").use {
            it.setInt(1, camp); it.setString(2, plot.name)
            it.executeQuery().use { rows -> if (rows.next()) rows.getBytes(1) else null }
        }
    }

    /** A yard that's still being made flat, so nobody can build in it yet. */
    fun isClosed(camp: Int, plot: Plot) = plot in of(camp).levels && plot !in copies(camp)

    fun of(camp: Int): Build = byCamp[camp] ?: Build(camp)

    fun change(camp: Int, edit: (Build) -> Build): CompletableFuture<Build> {
        var old: Build? = null
        var saved = false
        return database.run { db ->
            old = byCamp[camp]
            val after = edit(of(camp))
            db.prepareStatement("MERGE INTO ft_builds (camp, stage, spent, land, colour, levels, clear_at, clear_by, clear_tell) KEY (camp) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)").use {
                it.setInt(1, camp); it.setInt(2, after.stage); it.setInt(3, after.spent); it.setString(4, after.land?.name)
                it.setString(5, after.colour); it.setString(6, Pairs.write(after.levels.mapKeys { (plot) -> plot.name }))
                it.setObject(7, after.clearing?.at); it.setObject(8, after.clearing?.by); it.setString(9, after.clearing?.tell.orEmpty().joinToString(";")); it.executeUpdate()
            }
            byCamp[camp] = after
            saved = true
            after
        }.whenComplete { _, error -> if (error != null && saved) old?.let { byCamp[camp] = it } ?: byCamp.remove(camp) }
    }
}

/** A few names with a number, in one column: `logs=12;cobblestone=64`. */
object Pairs {
    fun write(all: Map<String, Int>): String = all.entries.joinToString(";") { "${it.key}=${it.value}" }

    fun read(text: String): Map<String, Int> = text.split(';').filter(String::isNotEmpty).associate { it.substringBefore('=') to it.substringAfter('=').toInt() }
}
