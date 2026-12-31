package dev.femtowns.plugin.buildings

/**
 * The order in which a building's blocks are placed: from the ground up, and first everything that stands by itself.
 * A lantern, a door or a flower would drop off if the block it needs isn't there yet, and water would run away.
 */
object BuildOrder {
    enum class Step { SOLID, ATTACHED, WATER }

    /** [name] is the block's name without `minecraft:`. */
    fun step(name: String): Step = when {
        name == "water" -> Step.WATER
        name in ATTACHED || ATTACHED_ENDINGS.any(name::endsWith) -> Step.ATTACHED
        else -> Step.SOLID
    }

    /** Sorts [blocks] without changing the order of ones that are equal, so both halves of a door stay in order. */
    fun <T> sort(blocks: List<T>, name: (T) -> String, y: (T) -> Int): List<T> =
        blocks.sortedWith(compareBy<T> { step(name(it)) }.thenBy(y))

    private val ATTACHED_ENDINGS = listOf("_door", "_bed", "_banner", "_carpet", "_pressure_plate", "_tulip")
    private val ATTACHED = setOf(
        "lantern", "lever", "bell", "ladder", "wheat", "carrots", "potatoes", "beetroots", "poppy", "cornflower", "oxeye_daisy", "dandelion",
        "azure_bluet", "fern", "lily_of_the_valley", "blue_orchid", "allium", "dead_bush",
    )
}
