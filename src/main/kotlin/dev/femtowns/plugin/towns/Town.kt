package dev.femtowns.plugin.towns

import java.util.UUID

/** Never changes: [TownRegistry] swaps it for a new one. [x] and [z] are the campfire. */
data class Town(
    val id: Int,
    val camp: Int,
    val world: UUID,
    val x: Int,
    val z: Int,
    val founder: UUID,
    val founderName: String,
    val name: String,
    /** The land's name and id in Lands. The id is only known once the land is made. */
    val landName: String,
    val land: String? = null,
    val state: State = State.CLAIMING,
    val stage: Int = 1,
    /** All the money its stages cost so far. */
    val paid: Int = 0,
    val claimedAt: Long = 0,
    val renamedAt: Long? = null,
    /** When the founder was last online. */
    val seenAt: Long = 0,
    val helpers: List<Helper> = emptyList(),
) {
    /** A helper is only one once they [accepted]. */
    data class Helper(val player: UUID, val name: String, val accepted: Boolean = false)

    /**
     * What to do after the server stopped halfway:
     * CLAIMING: nothing is paid yet, so the land goes and it's a camp again.
     * PAYING: it may be paid, so it's finished. A free camp is better than money for nothing.
     * LEAVING: the land still has to be deleted.
     */
    enum class State { CLAIMING, PAYING, ACTIVE, LEAVING, GONE }

    fun isFounder(player: UUID) = founder == player
    fun isHelper(player: UUID) = helpers.any { it.accepted && it.player == player }
    fun isInvited(player: UUID) = helpers.any { !it.accepted && it.player == player }
}

/** What a town can be called. The characters are limited, because the name also goes into Lands, which reads colour codes. */
object TownNames {
    const val SHORTEST = 3
    const val LONGEST = 24
    private val allowed = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N} '-]*")

    enum class Problem { LENGTH, CHARACTERS, BAD_WORD }

    fun clean(typed: String) = typed.trim().replace(Regex("\\s+"), " ")

    fun problem(name: String, badWords: List<String>): Problem? = when {
        name.length !in SHORTEST..LONGEST -> Problem.LENGTH
        !allowed.matches(name) -> Problem.CHARACTERS
        letters(name).let { plain -> badWords.any { word -> letters(word).let { it.isNotEmpty() && it in plain } } } -> Problem.BAD_WORD
        else -> null
    }

    /** Two names that only differ in capitals are the same. */
    fun key(name: String) = name.lowercase(java.util.Locale.ROOT)

    /** Only the letters, and digits that are used as letters, so "h1t-l e r" is still found. */
    private fun letters(text: String): String = java.text.Normalizer.normalize(key(text), java.text.Normalizer.Form.NFKD).mapNotNull { char ->
        when (char) {
            '0' -> 'o'; '1' -> 'i'; '3' -> 'e'; '4' -> 'a'; '5' -> 's'; '7' -> 't'
            else -> char.takeIf(Char::isLetter)
        }
    }.joinToString("")
}
