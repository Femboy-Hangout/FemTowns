package dev.femtowns.plugin.workers

import dev.femtowns.plugin.Messages
import dev.femtowns.plugin.buildings.Pairs
import dev.femtowns.plugin.storage.Database
import dev.femtowns.plugin.storage.Receipts
import dev.femtowns.plugin.towns.pauseForTest
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.sql.Connection
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level

/**
 * What's on its way from a worker's storage to a player. It's written down in the same go as taking it out of the storage, and
 * crossed out once they have it. So whenever the server stops, they get it exactly once.
 */
class Parcels(private val plugin: Plugin, private val database: Database, private val receipts: Receipts) : Listener {
    data class Parcel(val player: UUID, val kind: Worker.Kind, val items: Map<String, Int>, val id: UUID = UUID.randomUUID())

    /** From before the last start, or they left just before they got it. */
    private val owed = ConcurrentHashMap<UUID, Parcel>()

    init {
        database.run { db ->
            db.createStatement().use { statement ->
                statement.executeQuery("SELECT id, player, kind, items FROM ft_parcels").use { rows ->
                    while (rows.next()) keep(Parcel(rows.getObject(2, UUID::class.java), Worker.Kind.valueOf(rows.getString(3)), Pairs.read(rows.getString(4)), rows.getObject(1, UUID::class.java)))
                }
            }
        }.join()
    }

    /** On the database's thread, together with emptying the storage. */
    fun write(db: Connection, parcel: Parcel) {
        db.prepareStatement("INSERT INTO ft_parcels (id, player, kind, items) VALUES (?, ?, ?, ?)").use {
            it.setObject(1, parcel.id); it.setObject(2, parcel.player); it.setString(3, parcel.kind.name); it.setString(4, Pairs.write(parcel.items)); it.executeUpdate()
        }
    }

    /** They get it when they join. */
    fun keep(parcel: Parcel) { owed[parcel.id] = parcel }

    /** On the player's thread. */
    fun hand(player: Player, parcel: Parcel) {
        val id = parcel.id.toString()
        if (!receipts.has(player, id)) {
            for ((name, count) in parcel.items) {
                val item = Material.matchMaterial(name) ?: continue
                var left = count
                while (left > 0) {
                    val some = minOf(left, item.maxStackSize)
                    left -= some
                    // There was room a moment ago. If there isn't anymore, it's at their feet.
                    player.inventory.addItem(ItemStack(item, some)).values.forEach { player.world.dropItem(player.location, it) }
                }
            }
            receipts.sign(player, id)
        }
        pauseForTest("work-given")
        database.run { db -> db.prepareStatement("DELETE FROM ft_parcels WHERE id = ?").use { it.setObject(1, parcel.id); it.executeUpdate() } }
            .whenComplete { _, error -> if (error != null) plugin.logger.log(Level.WARNING, "Couldn't save that ${player.name} got what a worker made. The next time they join tries again.", error) }
    }

    @EventHandler fun join(event: PlayerJoinEvent) = check(event.player)

    fun check(player: Player) {
        for (parcel in owed.values.filter { it.player == player.uniqueId && owed.remove(it.id) != null }) player.scheduler.runDelayed(plugin, {
            val missed = !receipts.has(player, parcel.id.toString())
            hand(player, parcel)
            if (missed) player.sendMessage(Messages.text("workers.owed", "worker" to Messages.text(parcel.kind.label), "items" to Workers.list(parcel.items)))
        }, { keep(parcel) }, 60)
    }
}
