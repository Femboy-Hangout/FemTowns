package dev.femtowns.plugin.towns

import org.bukkit.Material
import org.bukkit.Tag
import org.bukkit.inventory.ItemStack

/** What can be asked for when a town grows. [id] is its name in config.yml, in the database, and after `grow.` in messages.yml. */
enum class Needed(val id: String, val icon: Material) {
    LOGS("logs", Material.OAK_LOG),
    COBBLESTONE("cobblestone", Material.COBBLESTONE),
    STONE_BRICKS("stone-bricks", Material.STONE_BRICKS),
    IRON("iron", Material.IRON_INGOT),
    DIAMONDS("diamonds", Material.DIAMOND);

    /** Something with a name, or a custom item made of it, doesn't count. */
    fun fits(item: ItemStack?): Boolean {
        if (item == null || item.hasItemMeta()) return false
        return if (this == LOGS) Tag.LOGS.isTagged(item.type) else item.type == icon
    }

    companion object {
        fun of(id: String): Needed = entries.first { it.id == id }
    }
}
