package dev.femtowns.plugin.lands

/** Builds land names Lands accepts: 5 to 24 characters, no spaces, only plain letters, digits and underscores. */
object LandNames {
    private const val MAX = 24
    private const val SUFFIX = "_Town"

    /** The names to try in order: `Alex_Town`, `Alex_Town2`, ... Bedrock prefixes (`.`, `*`) and spaces are cleaned up. */
    fun candidates(player: String): Sequence<String> {
        val clean = player.replace(Regex("[^A-Za-z0-9_]+"), "_").trim('_').ifEmpty { "Player" }
        return (1..99).asSequence().map { number ->
            val ending = if (number == 1) SUFFIX else "$SUFFIX$number"
            clean.take(MAX - ending.length) + ending
        }
    }
}
