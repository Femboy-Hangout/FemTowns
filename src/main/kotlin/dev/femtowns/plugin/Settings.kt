package dev.femtowns.plugin

import dev.femtowns.plugin.residents.RepairPrices
import org.bukkit.configuration.ConfigurationSection

/** Everything in config.yml. Never changes: a reload makes a new one. */
data class Settings(
    val bedrockForms: Boolean = true,
    val camps: Camps = Camps(),
    val towns: Towns = Towns(),
    val claim: Claim = Claim(),
    val homestead: Growing = HOMESTEAD,
    val township: Growing = TOWNSHIP,
    val marketTown: Growing = MARKET_TOWN,
    val upkeep: UpkeepPrices = UpkeepPrices(),
    val inn: Inn = Inn(),
    val smith: Smith = Smith(),
    val stable: Stable = Stable(),
    val explorer: Explorer = Explorer(),
) {
    /** What growing to [stage] costs. */
    fun growing(stage: Int) = when (stage) { 2 -> homestead; 3 -> township; 4 -> marketTown; else -> error("There's nothing to pay for stage $stage") }

    data class Camps(
        val smellDistance: Int = 150,
        val announceFound: Boolean = true,
    )

    data class Towns(
        val mostOnServer: Int = 40,
        /** 0 = as many as there's room for. */
        val newPerDay: Int = 3,
        val perPlayer: Int = 1,
        val daysUntilNextClaim: Int = 7,
        val playtimeHours: Int = 5,
        val helpers: Int = 3,
        val daysBetweenRenames: Int = 7,
        val badWords: List<String> = BAD_WORDS,
    )

    /** What a camp costs. */
    data class Claim(val money: Int = 500, val bread: Int = 16)

    /** What growing to the next stage costs. [materials] are named like in [dev.femtowns.plugin.towns.Needed]. */
    data class Growing(val money: Int, val materials: Map<String, Int>)

    /** What a town pays a week. A camp pays nothing. */
    data class UpkeepPrices(val homestead: Int = 150, val township: Int = 300, val marketTown: Int = 600) {
        fun of(stage: Int) = when (stage) { 1 -> 0; 2 -> homestead; 3 -> township; else -> marketTown }
    }

    /** What a meal costs, how many minutes it works, and how many minutes until the next one. */
    data class Inn(val price: Int = 25, val minutes: Int = 10, val wait: Int = 60)

    /** What the horses in the three stalls cost, from the cheapest to the best. */
    data class Stable(val prices: List<Int> = listOf(250, 500, 1000))

    /** What a tip costs: [near] for what a Township knows, [far] for a Market Town. At most [blocks] away, and one per player every [hours]. */
    data class Explorer(val near: Int = 100, val far: Int = 500, val blocks: Int = 5000, val hours: Int = 24)

    data class Smith(
        val prices: RepairPrices = RepairPrices(),
        val marketTownDiscount: Int = 20,
    )

    companion object {
        const val FILE = "config.yml"
        val HOMESTEAD = Growing(2_500, mapOf("logs" to 256, "cobblestone" to 128))
        val TOWNSHIP = Growing(7_500, mapOf("logs" to 512, "stone-bricks" to 256, "iron" to 64))
        val MARKET_TOWN = Growing(20_000, mapOf("stone-bricks" to 512, "iron" to 128, "diamonds" to 32))
        private val BAD_WORDS = listOf("nigger", "nigga", "faggot", "tranny", "retard", "rapist", "hitler", "nazi", "cunt")

        /** Reads [yaml]. Anything missing or wrong uses its default; wrong values are told to [warn]. */
        fun read(yaml: ConfigurationSection, warn: (String) -> Unit): Settings {
            fun number(key: String, default: Int, range: IntRange): Int {
                if (!yaml.contains(key, true)) return default
                val value = yaml.get(key)
                if (value is Int && value in range) return value
                warn("[$FILE] '$key' has to be a whole number from ${range.first} to ${range.last}, not '$value' - using $default.")
                return default
            }

            fun toggle(key: String, default: Boolean): Boolean {
                if (!yaml.contains(key, true)) return default
                (yaml.get(key) as? Boolean)?.let { return it }
                warn("[$FILE] '$key' has to be true or false, not '${yaml.get(key)}' - using $default.")
                return default
            }

            fun words(key: String, default: List<String>): List<String> {
                if (!yaml.contains(key, true)) return default
                if (yaml.isList(key)) return yaml.getStringList(key)
                warn("[$FILE] '$key' has to be a list - using the default.")
                return default
            }

            fun growing(stage: String, usual: Growing) = Growing(
                number("$stage.money", usual.money, 0..1_000_000),
                usual.materials.mapValues { (material, count) -> number("$stage.$material", count, 0..10_000) }.filterValues { it > 0 },
            )

            val camps = Camps()
            val towns = Towns()
            val claim = Claim()
            val upkeep = UpkeepPrices()
            val inn = Inn()
            val smith = Smith()
            val price = 1..1_000_000
            return Settings(
                bedrockForms = toggle("bedrock-forms", true),
                camps = Camps(
                    smellDistance = number("camps.smell-distance", camps.smellDistance, 0..1000),
                    announceFound = toggle("camps.announce-found", camps.announceFound),
                ),
                towns = Towns(
                    mostOnServer = number("towns.most-on-server", towns.mostOnServer, 0..1000),
                    newPerDay = number("towns.new-per-day", towns.newPerDay, 0..1000),
                    perPlayer = number("towns.per-player", towns.perPlayer, 1..100),
                    daysUntilNextClaim = number("towns.days-until-next-claim", towns.daysUntilNextClaim, 0..365),
                    playtimeHours = number("towns.playtime-hours", towns.playtimeHours, 0..10_000),
                    helpers = number("towns.helpers", towns.helpers, 0..50),
                    daysBetweenRenames = number("towns.days-between-renames", towns.daysBetweenRenames, 0..365),
                    badWords = words("towns.bad-words", towns.badWords),
                ),
                claim = Claim(
                    money = number("claim.money", claim.money, 0..1_000_000),
                    // No more than fits in an inventory.
                    bread = number("claim.bread", claim.bread, 0..2304),
                ),
                homestead = growing("homestead", HOMESTEAD),
                township = growing("township", TOWNSHIP),
                marketTown = growing("market-town", MARKET_TOWN),
                upkeep = UpkeepPrices(
                    homestead = number("upkeep.homestead", upkeep.homestead, 0..1_000_000),
                    township = number("upkeep.township", upkeep.township, 0..1_000_000),
                    marketTown = number("upkeep.market-town", upkeep.marketTown, 0..1_000_000),
                ),
                inn = Inn(
                    price = number("inn.price", inn.price, 0..1_000_000),
                    minutes = number("inn.minutes", inn.minutes, 1..1440),
                    wait = number("inn.wait-minutes", inn.wait, 0..10_080),
                ),
                smith = Smith(
                    prices = RepairPrices(
                        simple = number("smith.simple", smith.prices.simple, price),
                        diamond = number("smith.diamond", smith.prices.diamond, price),
                        netherite = number("smith.netherite", smith.prices.netherite, price),
                        rare = number("smith.rare", smith.prices.rare, price),
                    ),
                    marketTownDiscount = number("smith.market-town-discount", smith.marketTownDiscount, 0..99),
                ),
                stable = Stable(listOf("stable.simple", "stable.good", "stable.best").zip(Stable().prices) { key, usual -> number(key, usual, price) }),
                explorer = Explorer().let { Explorer(
                    near = number("explorer.near", it.near, 0..1_000_000),
                    far = number("explorer.far", it.far, 0..1_000_000),
                    blocks = number("explorer.blocks", it.blocks, 500..10_000),
                    hours = number("explorer.hours", it.hours, 0..8760),
                ) },
            )
        }
    }
}
