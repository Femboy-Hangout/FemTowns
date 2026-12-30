package dev.femtowns.plugin.storage

import java.io.File
import java.sql.Connection
import java.util.Properties
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * The H2 database in `plugins/FemTowns/database.mv.db`. Everything runs on its own thread, one job after the other, so
 * the server never waits for the disk and two jobs can never mix. A job is all or nothing: if it throws, everything it
 * changed is undone.
 *
 * [upgrades] brings an older database up to date: the first entry makes version 1 out of an empty one, the second
 * makes version 2, and so on. Never change an entry that has been released, always add a new one.
 */
class Database(private val folder: File, private val upgrades: List<List<String>> = UPGRADES) : AutoCloseable {
    private val thread = Executors.newSingleThreadExecutor { job -> Thread(job, "FemTowns database") }
    private val connection: Connection

    init {
        folder.mkdirs()
        try {
            // The driver is used directly, not through DriverManager, so another plugin's H2 can't get in the way.
            // DB_CLOSE_ON_EXIT=FALSE: close() does it, after the last job. WRITE_DELAY=0: what's committed is on the disk, also if the
            // server crashes right after. Otherwise H2 waits up to half a second, and a payment could be forgotten.
            connection = org.h2.Driver().connect(
                "jdbc:h2:file:${File(folder, "database").absolutePath};DB_CLOSE_ON_EXIT=FALSE;WRITE_DELAY=0",
                Properties().apply { put("user", "sa"); put("password", "") },
            ) ?: error("H2 refused the database")
            try {
                upgrade()
                connection.autoCommit = false
            } catch (e: Exception) {
                connection.close()
                throw e
            }
        } catch (e: Exception) {
            thread.shutdown()
            throw e
        }
    }

    /** Runs [job] on the database thread. The answer arrives there too: go back to the right scheduler before using it. */
    fun <T> run(job: (Connection) -> T): CompletableFuture<T> {
        val answer = CompletableFuture<T>()
        try {
            thread.execute {
                try {
                    val result = job(connection)
                    connection.commit()
                    answer.complete(result)
                } catch (e: Throwable) {
                    runCatching { connection.rollback() }
                    answer.completeExceptionally(e)
                }
            }
        } catch (e: RejectedExecutionException) {
            answer.completeExceptionally(IllegalStateException("The database is already closed", e))
        }
        return answer
    }

    private fun upgrade() {
        connection.createStatement().use { it.execute("CREATE TABLE IF NOT EXISTS ft_version (version INT NOT NULL)") }
        val version = connection.createStatement().use { statement ->
            statement.executeQuery("SELECT MAX(version) FROM ft_version").use { if (it.next()) it.getInt(1) else 0 }
        }
        // An older FemTowns doesn't know what's in there, and could break it.
        check(version <= upgrades.size) { "the database was made by a newer FemTowns (version $version, this one knows ${upgrades.size})" }
        if (version == upgrades.size) return
        if (version > 0) {
            val copy = File(folder, "database-before-version-${upgrades.size}.zip")
            if (!copy.exists()) connection.prepareStatement("BACKUP TO ?").use { it.setString(1, copy.absolutePath); it.execute() }
        }
        // H2 saves every CREATE and ALTER right away, so each version is noted as soon as it's done.
        for (next in version until upgrades.size) {
            connection.createStatement().use { statement ->
                upgrades[next].forEach(statement::execute)
                statement.execute("INSERT INTO ft_version VALUES (${next + 1})")
            }
        }
    }

    /** Finishes the jobs that are waiting, then closes. */
    override fun close() {
        thread.shutdown()
        thread.awaitTermination(30, TimeUnit.SECONDS)
        connection.close()
    }

    companion object {
        /** Statements have to be safe to run twice (IF NOT EXISTS). */
        val UPGRADES: List<List<String>> = listOf(
            // 0.3.0: camps. x and z are the campfire; y is empty until someone has been near.
            listOf(
                """
                CREATE TABLE IF NOT EXISTS ft_camps (
                    id INT PRIMARY KEY, world UUID NOT NULL, x INT NOT NULL, z INT NOT NULL, y INT,
                    made_at BIGINT NOT NULL, found_by UUID, found_at BIGINT, removed BOOLEAN DEFAULT FALSE NOT NULL,
                    UNIQUE (world, x, z)
                )
                """,
                "CREATE TABLE IF NOT EXISTS ft_staff_log (id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, at BIGINT NOT NULL, who VARCHAR(64) NOT NULL, what VARCHAR(500) NOT NULL)",
            ),
            // 0.4.0: towns. x and z are the campfire, state is Town.State. A town that's given up stays, as GONE.
            listOf(
                """
                CREATE TABLE IF NOT EXISTS ft_towns (
                    id INT PRIMARY KEY, camp INT NOT NULL, world UUID NOT NULL, x INT NOT NULL, z INT NOT NULL,
                    founder UUID NOT NULL, founder_name VARCHAR(64) NOT NULL, name VARCHAR(64) NOT NULL,
                    land_name VARCHAR(64) NOT NULL, land VARCHAR(64), state VARCHAR(16) NOT NULL, stage INT NOT NULL,
                    paid INT NOT NULL, claimed_at BIGINT NOT NULL, renamed_at BIGINT, seen_at BIGINT NOT NULL
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS ft_helpers (
                    town INT NOT NULL, player UUID NOT NULL, name VARCHAR(64) NOT NULL, accepted BOOLEAN NOT NULL, at INT NOT NULL,
                    PRIMARY KEY (town, player)
                )
                """,
                "CREATE TABLE IF NOT EXISTS ft_players (player UUID PRIMARY KEY, left_at BIGINT, allowed BOOLEAN DEFAULT FALSE NOT NULL)",
                "CREATE TABLE IF NOT EXISTS ft_stats (id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, at BIGINT NOT NULL, what VARCHAR(32) NOT NULL, playtime_hours INT NOT NULL, balance BIGINT NOT NULL, price INT NOT NULL)",
            ),
        )
    }
}
