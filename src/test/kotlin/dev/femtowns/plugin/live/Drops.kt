package dev.femtowns.plugin.live

/** Which things on the ground after building are fine. Everything else is a mistake, like a crop or a torch that fell off. */
object Drops {
    /** More than this isn't a bit of grass anymore. For a whole town. */
    const val MOST_SEEDS = 3

    /** One that `/femtowns buildtest` found: `2: SECOND_HOUSE dropped 1 wheat_seeds at 5 70 20`. */
    private val DROP = Regex(": (\\w+) dropped (\\d+) (\\w+) at ")
    /** Leaves that fall leave these, like after chopping a tree. */
    private val FROM_LEAVES = Regex("\\w+_sapling|stick|apple")

    /**
     * What's really wrong in one town. Grass that breaks in natural land sometimes leaves seeds. But so does wheat, so seeds at the
     * farm are always wrong, and so are more than [MOST_SEEDS].
     */
    fun mistakes(wrong: List<String>): List<String> {
        fun isSeeds(line: String) = DROP.find(line)?.destructured?.let { (plot, _, item) -> item == "wheat_seeds" && plot != "FARM" } == true
        fun isFromLeaves(line: String) = DROP.find(line)?.let { FROM_LEAVES.matches(it.groupValues[3]) } == true
        // Every line counts, also when two are the same: that's two things on one block.
        val fewSeeds = wrong.filter(::isSeeds).sumOf { DROP.find(it)!!.groupValues[2].toInt() } <= MOST_SEEDS
        return wrong.filterNot { isFromLeaves(it) || fewSeeds && isSeeds(it) }
    }
}
