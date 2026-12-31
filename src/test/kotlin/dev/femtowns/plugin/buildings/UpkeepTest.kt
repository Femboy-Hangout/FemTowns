package dev.femtowns.plugin.buildings

import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpkeepTest {
    private val start = Instant.parse("2027-01-04T12:00:00Z")
    private fun day(days: Long) = start + Duration.ofDays(days)
    private val price = 150L

    @Test
    fun `a full purse lasts four weeks after the first one`() {
        var town = Upkeep.start(start).fill(600, price)
        for (hour in 0..35 * 24 - 1L) town = town.check(start + Duration.ofHours(hour), price)
        assertEquals(Upkeep(due = day(35), purse = 0), town)
        assertTrue(town.check(day(35), price).paused)
    }

    @Test
    fun `it never holds more than four weeks`() {
        val town = Upkeep.start(start).fill(500, price)
        assertEquals(100, town.room(price))
        assertFailsWith<IllegalArgumentException> { town.fill(101, price) }
        assertEquals(700, town.room(300), "room again after an upgrade")
        assertEquals(0, Upkeep(start, purse = 1200).room(price))
    }

    @Test
    fun `half a week's money isn't taken`() {
        val town = Upkeep(day(7), purse = 149).check(day(7), price)
        assertEquals(Upkeep(day(7), purse = 149, paused = true), town)
    }

    @Test
    fun `a paused town pays one week and has no debt`() {
        val paused = Upkeep.start(start).check(day(7), price)
        val back = paused.fill(300, price).check(day(30), price)
        assertEquals(Upkeep(due = day(37), purse = 150), back)
    }

    @Test
    fun `weeks the server was off aren't charged`() {
        assertEquals(Upkeep(due = day(37), purse = 450), Upkeep(day(7), purse = 600).check(day(30), price))
    }

    @Test
    fun `staff hear about it after four unpaid weeks`() {
        val paused = Upkeep.start(start).check(day(7), price)
        assertEquals(0, paused.unpaidWeeks(day(13)))
        assertEquals(1, paused.unpaidWeeks(day(14)))
        assertFalse(paused.needsStaff(day(34)))
        assertTrue(paused.needsStaff(day(35)))
    }

    @Test
    fun `a camp costs nothing`() = assertEquals(Upkeep(due = day(107)), Upkeep.start(start).check(day(100), 0))

    @Test
    fun `staff don't hear about weeks the server was off`() {
        val town = Upkeep.start(start).check(day(50), price)
        assertEquals(Upkeep(due = day(50), paused = true), town)
        assertEquals(0, town.unpaidWeeks(day(50)))
        assertEquals(town, town.check(day(60), price), "The first day it wasn't paid stays the same")
    }

    @Test
    fun `turning upkeep off lets a paused town go on`() {
        val paused = Upkeep(day(7), purse = 100, paused = true)
        assertEquals(Upkeep(due = day(27), purse = 100), paused.check(day(20), 0))
        assertEquals(Upkeep(day(30)), Upkeep(day(30)).check(day(20), 0))
    }

    @Test
    fun `a new stage starts with a week that's paid already`() =
        assertEquals(Upkeep(due = day(17), purse = 450), Upkeep(day(12), purse = 450, paused = true).startAgain(day(10)))

    @Test
    fun `it says how long the purse lasts`() {
        assertEquals(day(21), Upkeep(day(7), purse = 449).paidUntil(price))
        assertEquals(day(7), Upkeep(day(7), purse = 449).paidUntil(0))
    }
}
