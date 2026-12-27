package dev.femtowns.plugin.storage

import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.sql.Connection
import java.util.concurrent.ExecutionException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DatabaseTest {
    @TempDir
    lateinit var folder: File

    private val first = listOf("CREATE TABLE IF NOT EXISTS camps (id INT PRIMARY KEY)")
    private val second = listOf("ALTER TABLE camps ADD COLUMN IF NOT EXISTS name VARCHAR(32) DEFAULT 'Camp'")

    private fun Connection.add(id: Int) = createStatement().use { it.executeUpdate("INSERT INTO camps (id) VALUES ($id)") }

    private fun Connection.count() =
        createStatement().use { statement -> statement.executeQuery("SELECT COUNT(*) FROM camps").use { it.next(); it.getInt(1) } }

    @Test
    fun `what's saved is still there after a restart`() {
        Database(folder, listOf(first)).use { it.run { db -> db.add(1) }.get() }
        Database(folder, listOf(first)).use { assertEquals(1, it.run { db -> db.count() }.get()) }
    }

    @Test
    fun `an older database is upgraded, keeps its rows and gets a backup first`() {
        Database(folder, listOf(first)).use { it.run { db -> db.add(1) }.get() }
        Database(folder, listOf(first, second)).use { database ->
            val name = database.run { db ->
                db.createStatement().use { statement -> statement.executeQuery("SELECT name FROM camps").use { it.next(); it.getString(1) } }
            }.get()
            assertEquals("Camp", name)
        }
        assertTrue(File(folder, "database-before-version-2.zip").length() > 0)
    }

    @Test
    fun `a database from a newer FemTowns is left alone`() {
        Database(folder, listOf(first, second)).close()
        assertFailsWith<IllegalStateException> { Database(folder, listOf(first)) }
        // And isn't locked by the failed try.
        Database(folder, listOf(first, second)).close()
    }

    @Test
    fun `a job that fails halfway changes nothing`() {
        Database(folder, listOf(first)).use { database ->
            assertFailsWith<ExecutionException> { database.run { db -> db.add(1); error("crash") }.get() }
            assertEquals(0, database.run { db -> db.count() }.get())
        }
    }

    @Test
    fun `closing finishes the jobs that are waiting`() {
        val database = Database(folder, listOf(first))
        repeat(200) { id -> database.run { db -> db.add(id) } }
        database.close()
        assertTrue(database.run { 1 }.isCompletedExceptionally, "A closed database has to refuse new jobs")
        Database(folder, listOf(first)).use { assertEquals(200, it.run { db -> db.count() }.get()) }
    }
}
