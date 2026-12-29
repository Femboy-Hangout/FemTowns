package dev.femtowns.plugin.camps

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertTrue

/** A wrong name in the data pack only shows up as a server that won't start, or a world without camps. */
class DataPackTest {
    private val pack = Path.of("src/main/resources/femtowns_datapack")
    private val texts = Files.walk(pack).use { files -> files.filter { it.extension == "json" }.toList() }.associateWith { it.readText() }

    private fun exists(path: String) = Files.isRegularFile(pack.resolve("data/femtowns/$path"))

    private fun named(field: String) = texts.values.flatMap { text -> Regex("\"$field\": \"#?femtowns:([^\"]+)\"").findAll(text).map { it.groupValues[1] } }

    @Test
    fun `everything the camps name exists`() {
        val wanted = named("location").map { "structure/$it.nbt" } +
            named("start_pool").map { "worldgen/template_pool/$it.json" } +
            named("structure").map { "worldgen/structure/$it.json" } +
            named("biomes").map { "tags/worldgen/biome/$it.json" }
        assertTrue(wanted.size >= 4, "The search finds too little: $wanted")
        assertTrue(wanted.all(::exists), "Missing: ${wanted.filterNot(::exists)}")
    }

    @Test
    fun `camps can be wherever villages can`() {
        val biomes = pack.resolve("data/femtowns/tags/worldgen/biome/has_structure/camp.json").readText()
        val missing = listOf("plains", "desert", "savanna", "snowy", "taiga").filterNot { "\"#minecraft:has_structure/village_$it\"" in biomes }
        assertTrue(missing.isEmpty(), "No camps in: $missing")
    }

    @Test
    fun `the pools the ground plan asks for exist`() {
        val plan = Path.of("tools/make_camp.py").readText()
        val pools = Regex("\"femtowns:(camp/[a-z]+)\"").findAll(plan).map { it.groupValues[1] }.toSet()
        assertTrue(pools.isNotEmpty())
        assertTrue(pools.all { exists("worldgen/template_pool/$it.json") }, "$pools")
    }

    @Test
    fun `none of the game's own buildings are copied into the jar`() {
        val files = Files.walk(pack).use { files -> files.filter { it.extension == "nbt" }.map { it.fileName.toString() }.toList() }
        assertTrue(files == listOf("centre.nbt"), "$files")
    }
}
