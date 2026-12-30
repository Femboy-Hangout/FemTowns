package dev.femtowns.plugin.towns

import kotlin.test.Test
import kotlin.test.assertEquals

class TownNamesTest {
    private fun problem(name: String) = TownNames.problem(name, listOf("hitler", "nazi"))

    @Test
    fun `normal names are fine`() {
        for (name in listOf("Elm", "Riverside", "St Mary's", "Low-Town 2", "Växjö", "A".repeat(24))) assertEquals(null, problem(name), name)
    }

    @Test
    fun `too short, too long and strange characters`() {
        assertEquals(TownNames.Problem.LENGTH, problem("ab"))
        assertEquals(TownNames.Problem.LENGTH, problem("A".repeat(25)))
        for (name in listOf("<red>Town", "&cTown", "§cTown", "Town\"s", " 'Town", "\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00")) assertEquals(TownNames.Problem.CHARACTERS, problem(name), name)
    }

    @Test
    fun `bad words are found when they're dressed up`() {
        for (name in listOf("Hitler", "H1tler Town", "h i t l e r", "New-NAZI-Town", "Hïtler")) assertEquals(TownNames.Problem.BAD_WORD, problem(name), name)
        assertEquals(null, TownNames.problem("Elm", listOf("", "  ")), "An empty word in the list can't block everything")
    }

    @Test
    fun `spaces are tidied`() = assertEquals("Low Town", TownNames.clean("  Low   Town "))
}
