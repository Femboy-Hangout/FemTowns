package dev.femtowns.plugin.live

import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Manages downloading/caching Paper or Folia from PaperMC Fill v3 API
 * and booting an isolated live server with the shaded FemTowns JAR installed.
 */
class LiveServerHarness(
    val platform: String,
    val mcVersion: String,
    private val repoRoot: Path,
    private val pluginJar: Path,
    /** Null: a server without Lands. */
    private val landsJar: Path?,
    private val otherPlugins: List<Path> = emptyList(),
    /** A new, normal world with structures, instead of the flat one that's kept between runs. */
    private val normalWorld: Boolean = false,
    /** Copied into the plugins folder, under the name in front of it. What was there goes. */
    private val pluginFiles: Map<String, Path> = emptyMap(),
    /** Starts with a new flat world, for tests that leave buildings behind. */
    private val freshWorld: Boolean = false,
    /** For who's staff, when there's no LuckPerms jar here. */
    private val downloadLuckPerms: Boolean = false,
    /** For `/plugman reload`. Always this version, so it's the same everywhere. */
    private val withPlugMan: Boolean = false,
) : AutoCloseable {

    val port: Int = pickFreePort()
    val serverDir: Path = repoRoot.resolve(".mc-test").resolve("live-$platform")
    private val cacheDir: Path = repoRoot.resolve(".mc-test").resolve("cache")
    private val latestLog: Path = serverDir.resolve("logs").resolve("latest.log")

    private var process: Process? = null
    private var stdinWriter: BufferedWriter? = null

    fun start(timeout: Duration = Duration.ofSeconds(180)) {
        prepare()
        launch(timeout)
    }

    /** Boots with everything as the last run left it, for restart checks. */
    fun restart(timeout: Duration = Duration.ofSeconds(180)) {
        stopAndAssertClean()
        launch(timeout)
    }

    /** Kills it without any warning, like a crash or a power cut. */
    fun crash() {
        val proc = checkNotNull(process) { "Not running" }
        proc.destroyForcibly().waitFor(30, TimeUnit.SECONDS)
        runCatching { stdinWriter?.close() }
        process = null
    }

    /** Boots with everything as it was left, for after a [crash]. */
    fun startAgain(timeout: Duration = Duration.ofSeconds(180)) = launch(timeout)

    /** Extra settings for Java, from the next start on. */
    var javaOptions: List<String> = emptyList()

    private fun prepare() {
        require(Files.isRegularFile(pluginJar)) { "Shaded plugin JAR not found at $pluginJar" }

        val pluginsDir = serverDir.resolve("plugins")
        Files.createDirectories(pluginsDir)

        // Reset previous plugin JAR, config, logs, ops, and playerdata for deterministic runs
        Files.list(pluginsDir).use { entries ->
            entries.filter { it.fileName.toString().endsWith(".jar") }
                .forEach { Files.deleteIfExists(it) }
        }
        deleteRecursively(pluginsDir.resolve("FemTowns"))
        // Permissions given in the last run would hide a mistake, or cause one.
        deleteRecursively(pluginsDir.resolve("LuckPerms"))
        // Balances from the last run.
        deleteRecursively(pluginsDir.resolve("FemEconomy"))
        deleteRecursively(serverDir.resolve("logs"))
        Files.deleteIfExists(serverDir.resolve("ops.json"))
        deleteRecursively(serverDir.resolve("world").resolve("players"))
        deleteRecursively(serverDir.resolve("world").resolve("playerdata"))
        deleteRecursively(serverDir.resolve("world").resolve("advancements"))
        deleteRecursively(serverDir.resolve("world").resolve("stats"))
        // The world persists between runs; drop its saved entities so mobs (flat-world slimes split and
        // multiply) and dropped items never pile up from one run into the next.
        deleteRecursively(serverDir.resolve("world").resolve("dimensions").resolve("minecraft").resolve("overworld").resolve("entities"))

        if (normalWorld) deleteRecursively(serverDir.resolve(NORMAL_WORLD))
        if (freshWorld) deleteRecursively(serverDir.resolve("world"))

        Files.copy(
            pluginJar,
            pluginsDir.resolve(pluginJar.fileName),
            StandardCopyOption.REPLACE_EXISTING,
        )
        // FemTowns doesn't load without it.
        Files.copy(ensureFloodgate(), pluginsDir.resolve("floodgate-spigot.jar"), StandardCopyOption.REPLACE_EXISTING)
        if (downloadLuckPerms) Files.copy(ensureLuckPerms(), pluginsDir.resolve("LuckPerms.jar"), StandardCopyOption.REPLACE_EXISTING)
        if (withPlugMan) Files.copy(ensurePlugMan(), pluginsDir.resolve("PlugManX.jar"), StandardCopyOption.REPLACE_EXISTING)
        for (jar in otherPlugins) Files.copy(jar, pluginsDir.resolve(jar.fileName), StandardCopyOption.REPLACE_EXISTING)
        if (landsJar != null) installLands(pluginsDir, landsJar)
        for ((name, source) in pluginFiles) {
            deleteRecursively(pluginsDir.resolve(name))
            source.toFile().copyRecursively(pluginsDir.resolve(name).toFile())
        }

        Files.writeString(serverDir.resolve("eula.txt"), "eula=true\n", StandardCharsets.US_ASCII)
        Files.writeString(
            serverDir.resolve("server.properties"),
            """
            online-mode=false
            white-list=false
            enforce-whitelist=false
            level-name=${if (normalWorld) NORMAL_WORLD else "world"}
            level-seed=${if (normalWorld) "femtowns" else ""}
            level-type=minecraft\:${if (normalWorld) "normal" else "flat"}
            generate-structures=$normalWorld
            allow-nether=false
            spawn-monsters=false
            spawn-animals=false
            spawn-npcs=$normalWorld
            spawn-protection=0
            view-distance=${if (normalWorld) 4 else 2}
            simulation-distance=2
            server-port=$port
            pause-when-empty-seconds=0
            """.trimIndent() + "\n",
            StandardCharsets.US_ASCII,
        )
        Files.writeString(
            serverDir.resolve("bukkit.yml"),
            """
            settings:
              allow-end: false
            """.trimIndent() + "\n",
            StandardCharsets.US_ASCII,
        )

    }

    private fun launch(timeout: Duration) {
        val serverJar = ensureServerJar()
        // Or the "Done" line of the run before would count for this one. It stays readable next to it.
        keepLog()
        if (Files.exists(latestLog)) Files.move(latestLog, latestLog.resolveSibling("before-restart.log"), StandardCopyOption.REPLACE_EXISTING)
        val stdoutLog = serverDir.resolve("live-stdout.log")
        val stderrLog = serverDir.resolve("live-stderr.log")
        Files.deleteIfExists(stdoutLog)
        Files.deleteIfExists(stderrLog)

        val javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val pb = ProcessBuilder(
            listOf(javaBin, "-Xms512M", "-Xmx1536M") + javaOptions + listOf("-jar", serverJar.toAbsolutePath().toString(), "--nogui"),
        )
            .directory(serverDir.toFile())
            .redirectOutput(stdoutLog.toFile())
            .redirectError(stderrLog.toFile())

        val startedProc = pb.start()
        process = startedProc
        stdinWriter = BufferedWriter(OutputStreamWriter(startedProc.outputStream, StandardCharsets.UTF_8))

        awaitLog(Regex("""Done \([0-9.,]+s\)!"""), timeout = timeout)

        // 26.x replaced the `spawn-monsters` server property with this game rule; without it slimes keep
        // spawning on the flat world, killing fake players and blocking block placement.
        val logBeforeRule = readLog().length
        sendConsoleCommand("gamerule spawn_monsters false")
        awaitLog(Regex("""spawn_monsters.*false"""), fromOffset = logBeforeRule)
    }

    /** Lands itself plus the test server's settings (limits, roles), but a clean database. */
    private fun installLands(pluginsDir: Path, landsJar: Path) {
        deleteRecursively(pluginsDir.resolve("Lands"))
        Files.copy(landsJar, pluginsDir.resolve(landsJar.fileName), StandardCopyOption.REPLACE_EXISTING)
        // LuckPerms gives the fake players Lands' player commands, like on the SMP (Folia ignores permissions.yml).
        val extras = landsJar.parent
        Files.list(extras).use { files ->
            files.filter { it.fileName.toString().startsWith("LuckPerms-Bukkit") }
                .forEach { Files.copy(it, pluginsDir.resolve(it.fileName), StandardCopyOption.REPLACE_EXISTING) }
        }
        val settings = landsJar.resolveSibling("Lands")
        val target = Files.createDirectories(pluginsDir.resolve("Lands"))
        for (name in listOf("config.yml", "player-limits.yml", "roles.yml", "levels.yml")) {
            val file = settings.resolve(name)
            if (Files.isRegularFile(file)) Files.copy(file, target.resolve(name), StandardCopyOption.REPLACE_EXISTING)
        }
        // Lands only lets people claim in the worlds on its list.
        val config = target.resolve("config.yml")
        if (normalWorld && Files.isRegularFile(config)) Files.writeString(config, Files.readString(config).replace(Regex("claim-worlds_list:(\\r?\\n)( *)- 'world'")) { "${it.value}${it.groupValues[1]}${it.groupValues[2]}- '$NORMAL_WORLD'" })
    }

    /** Swaps the plugin's jar for the same one under another name, like an update does. */
    fun swapPluginJar(newName: String, jar: Path = pluginJar) {
        val folder = serverDir.resolve("plugins")
        Files.copy(jar, folder.resolve(newName), StandardCopyOption.REPLACE_EXISTING)
        // Windows doesn't let go of a jar that's in use. A server on Linux does.
        runCatching { Files.delete(folder.resolve(pluginJar.fileName)) }
    }

    /** While it's off: the old jar goes and [jar] comes. Everything else stays, like when staff update it. */
    fun update(jar: Path) {
        val folder = serverDir.resolve("plugins")
        Files.delete(folder.resolve(pluginJar.fileName))
        Files.copy(jar, folder.resolve(jar.fileName))
    }

    fun sendConsoleCommand(command: String) {
        val writer = checkNotNull(stdinWriter) { "Server '$platform' is not running" }
        writer.write(command)
        writer.newLine()
        writer.flush()
    }

    fun readLog(): String =
        if (Files.isRegularFile(latestLog)) Files.readString(latestLog, StandardCharsets.UTF_8) else ""

    fun awaitLog(pattern: Regex, timeout: Duration = Duration.ofSeconds(30), fromOffset: Int = 0): String {
        val deadline = Instant.now().plus(timeout)
        while (Instant.now().isBefore(deadline)) {
            val content = readLog()
            val slice = if (fromOffset in 0..content.length) content.substring(fromOffset) else ""
            if (pattern.containsMatchIn(slice)) {
                return content
            }
            val proc = process
            if (proc != null && !proc.isAlive) {
                throw AssertionError(
                    "[$platform] Server exited prematurely (code=${proc.exitValue()}) while waiting for $pattern.\n" +
                        "--- latest.log ---\n$content",
                )
            }
            Thread.sleep(250)
        }
        throw AssertionError(
            "[$platform] Timed out waiting for log pattern $pattern.\n--- latest.log ---\n${readLog()}",
        )
    }

    fun stopAndAssertClean(timeout: Duration = Duration.ofSeconds(60)): String {
        val proc = process ?: return readLog()
        if (proc.isAlive) {
            runCatching { sendConsoleCommand("stop") }
            val exited = proc.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)
            if (!exited) {
                proc.destroyForcibly()
                throw AssertionError("[$platform] Server failed to shut down cleanly within ${timeout.seconds}s.")
            }
        }
        val exitCode = proc.exitValue()
        val logText = readLog()
        if (exitCode != 0) {
            throw AssertionError("[$platform] Server exited with non-zero code $exitCode.\n--- latest.log ---\n$logText")
        }

        val forbidden = listOf(
            Regex("Could not load plugin"),
            Regex("Error occurred while enabling FemTowns"),
            Regex("Error occurred while disabling FemTowns"),
            Regex("UnsupportedOperationException"),
            Regex("(?is)exception.{0,200}dev\\.femtowns"),
            Regex("(?is)dev\\.femtowns.{0,200}exception"),
            Regex("(?is)off owning region"),
        )
        for (pattern in forbidden) {
            if (pattern.containsMatchIn(logText)) {
                throw AssertionError("[$platform] Forbidden error pattern matched ($pattern).\n--- latest.log ---\n$logText")
            }
        }
        return logText
    }

    /** The next test throws the logs away, so every one is kept in `target/server-logs`. */
    private fun keepLog() {
        if (!Files.exists(latestLog)) return
        val test = Thread.currentThread().stackTrace.map { it.className.substringAfterLast('.') }.firstOrNull { it.endsWith("IT") } ?: "test"
        runCatching { Files.copy(latestLog, Files.createDirectories(repoRoot.resolve("target/server-logs")).resolve("${System.currentTimeMillis()}-$test.log")) }
    }

    override fun close() {
        try { shutDown() } finally { keepLog() }
    }

    private fun shutDown() {
        val proc = process ?: return
        if (proc.isAlive) {
            runCatching { sendConsoleCommand("stop") }
            if (!proc.waitFor(30, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
            }
        }
        runCatching { stdinWriter?.close() }
        process = null
        stdinWriter = null
    }

    private fun ensureServerJar(): Path {
        Files.createDirectories(cacheDir)
        val client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(30))
            .build()

        val apiUrl = "https://fill.papermc.io/v3/projects/$platform/versions/$mcVersion/builds/latest"
        val metaRequest = HttpRequest.newBuilder(URI.create(apiUrl))
            .header("User-Agent", USER_AGENT)
            .GET()
            .build()
        val metaResponse = client.send(metaRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        check(metaResponse.statusCode() == 200) {
            "[$platform] PaperMC Fill v3 API returned HTTP ${metaResponse.statusCode()} for $apiUrl"
        }

        val body = metaResponse.body()
        val defaultSection = body.substringAfter("\"server:default\"")
        val jarName = extractJsonString(defaultSection, "name")
        val jarUrl = extractJsonString(defaultSection, "url")
        val expectedSha256 = extractJsonString(defaultSection, "sha256").lowercase(Locale.ROOT)
        val jarPath = cacheDir.resolve(jarName)

        if (Files.isRegularFile(jarPath) && sha256(jarPath) == expectedSha256) {
            return jarPath
        }

        val downloadRequest = HttpRequest.newBuilder(URI.create(jarUrl))
            .header("User-Agent", USER_AGENT)
            .GET()
            .build()
        val tempPath = cacheDir.resolve("$jarName.part")
        val downloadResponse = client.send(downloadRequest, HttpResponse.BodyHandlers.ofFile(tempPath))
        check(downloadResponse.statusCode() == 200) {
            Files.deleteIfExists(tempPath)
            "[$platform] Failed to download $jarName (HTTP ${downloadResponse.statusCode()})"
        }
        val actualSha = sha256(tempPath)
        if (actualSha != expectedSha256) {
            Files.deleteIfExists(tempPath)
            throw IllegalStateException("[$platform] SHA-256 mismatch for $jarName: expected $expectedSha256, got $actualSha")
        }
        Files.move(tempPath, jarPath, StandardCopyOption.REPLACE_EXISTING)
        return jarPath
    }

    private fun ensureFloodgate(): Path {
        Files.createDirectories(cacheDir)
        val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(30)).build()
        val url = "https://download.geysermc.org/v2/projects/floodgate/versions/latest/builds/latest"
        fun request(address: String) = HttpRequest.newBuilder(URI.create(address)).header("User-Agent", USER_AGENT).GET().build()
        val build = client.send(request(url), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        val jar = cacheDir.resolve("floodgate-spigot.jar")
        // Their site is down now and then. The one from last time was checked when it was downloaded.
        if (build.statusCode() >= 500 && Files.isRegularFile(jar)) return jar.also { println("Floodgate's site is down (HTTP ${build.statusCode()}), using the jar from last time") }
        check(build.statusCode() == 200) { "Floodgate's download page returned HTTP ${build.statusCode()}" }
        val expected = extractJsonString(build.body().substringAfter("\"spigot\""), "sha256").lowercase(Locale.ROOT)
        if (Files.isRegularFile(jar) && sha256(jar) == expected) return jar
        val part = cacheDir.resolve("floodgate-spigot.jar.part")
        check(client.send(request("$url/downloads/spigot"), HttpResponse.BodyHandlers.ofFile(part)).statusCode() == 200) { "Couldn't download Floodgate" }
        check(sha256(part) == expected) { "Floodgate's download is damaged" }
        return Files.move(part, jar, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun extractJsonString(json: String, field: String): String {
        val regex = Regex(""""$field"\s*:\s*"([^"]+)"""")
        return regex.find(json)?.groupValues?.get(1)
            ?: throw IllegalStateException("Could not extract JSON field '$field' from Fill API response")
    }

    private fun ensureLuckPerms() = ensure("LuckPerms", LUCKPERMS, LUCKPERMS_SHA512)

    private fun ensurePlugMan() = ensure("PlugManX", PLUGMAN, PLUGMAN_SHA512)

    private fun ensure(name: String, url: String, sha512: String): Path {
        Files.createDirectories(cacheDir)
        val jar = cacheDir.resolve(url.substringAfterLast('/'))
        if (Files.isRegularFile(jar) && hash(jar, "SHA-512") == sha512) return jar
        val part = cacheDir.resolve("${name.lowercase()}.jar.part")
        val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(30)).build()
        val request = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", USER_AGENT).GET().build()
        check(client.send(request, HttpResponse.BodyHandlers.ofFile(part)).statusCode() == 200) { "Couldn't download $name" }
        check(hash(part, "SHA-512") == sha512) { "The download of $name is damaged" }
        return Files.move(part, jar, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun sha256(file: Path) = hash(file, "SHA-256")

    private fun hash(file: Path, kind: String): String {
        val digest = MessageDigest.getInstance(kind)
        Files.newInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun deleteRecursively(path: Path) {
        if (!Files.exists(path)) return
        Files.walk(path).use { stream ->
            stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun pickFreePort(): Int = ServerSocket(0).use { it.localPort }

    companion object {
        private const val NORMAL_WORLD = "world-normal"
        private const val LUCKPERMS = "https://cdn.modrinth.com/data/Vebnzrzj/versions/kDV5uNjT/LuckPerms-Bukkit-5.5.95.jar"
        private const val LUCKPERMS_SHA512 = "4d9fab157dafa710fb3277b2b5ade1d01590e14cef17e0210acc36360aa3d5a0987d5878424c8c4f643ea1922870c63e2026180092a49cf33d6eaa0db111648f"
        private const val PLUGMAN = "https://cdn.modrinth.com/data/yro4niHu/versions/j22EUw2Y/PlugManX-3.2.1.jar"
        private const val PLUGMAN_SHA512 = "69a516b0e13c44b5ed22478804cf9526022d44f89750180c34c72fd94eac0bbddce27abd4032a4edfcfdcf14d56b239b7da61428f25e0d64b4770958a5d0065e"
        private const val USER_AGENT = "plugin-live-test/1.0"
    }
}
