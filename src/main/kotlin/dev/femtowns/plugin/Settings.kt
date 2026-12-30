package dev.femtowns.plugin

import dev.femtowns.plugin.residents.RepairPrices
import org.bukkit.configuration.ConfigurationSection

/** Everything in config.yml. Never changes: a reload makes a new one. */
data class Settings(
    val bedrockForms: Boolean = true,
    val camps: Camps = Camps(),
    val towns: Towns = Towns(),
    val claim: Claim = Claim(),
    val smith: Smith = Smith(),
) {
    data class Camps(
        val smellDistance: Int = 150,
        val announceFound: Boolean = true,
    )

    data class Towns(
        val mostOnServer: Int = 40,
        val perPlayer: Int = 1,
        val daysUntilNextClaim: Int = 7,
        val playtimeHours: Int = 5,
        val helpers: Int = 3,
        val daysBetweenRenames: Int = 7,
        val badWords: List<String> = BAD_WORDS,
    )

    /** What a camp costs. */
    data class Claim(val money: Int = 500, val bread: Int = 16)

    data class Smith(
        val prices: RepairPrices = RepairPrices(),
        val marketTownDiscount: Int = 20,
    )

    companion object {
        const val FILE = "config.yml"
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

            val camps = Camps()
            val towns = Towns()
            val claim = Claim()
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
                smith = Smith(
                    prices = RepairPrices(
                        simple = number("smith.simple", smith.prices.simple, price),
                        diamond = number("smith.diamond", smith.prices.diamond, price),
                        netherite = number("smith.netherite", smith.prices.netherite, price),
                        rare = number("smith.rare", smith.prices.rare, price),
                    ),
                    marketTownDiscount = number("smith.market-town-discount", smith.marketTownDiscount, 0..99),
                ),
            )
        }
    }
}
