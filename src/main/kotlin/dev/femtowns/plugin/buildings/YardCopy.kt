package dev.femtowns.plugin.buildings

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * What every block of a yard was before anyone could build there, from [bottom] up. Above and below that it's all air. A block is
 * the text the game uses, like `minecraft:oak_stairs[facing=east]`.
 */
class YardCopy private constructor(val bottom: Int, val width: Int, val depth: Int, private val kinds: List<String>, private val cells: ShortArray) {
    val height get() = cells.size / (width * depth)
    val top get() = bottom + height - 1

    /** [x] and [z] count from the yard's own corner, [y] is the real height. */
    fun at(x: Int, y: Int, z: Int): String = if (y !in bottom..top) AIR else kinds[cells[((y - bottom) * depth + z) * width + x].toInt()]

    fun write(): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(bytes)).use { out ->
            out.writeByte(1)
            for (number in listOf(bottom, width, depth, height, kinds.size)) out.writeInt(number)
            kinds.forEach(out::writeUTF)
            for (cell in cells) out.writeShort(cell.toInt())
        }
        return bytes.toByteArray()
    }

    companion object {
        const val AIR = "minecraft:air"

        fun make(bottom: Int, top: Int, width: Int, depth: Int, block: (x: Int, y: Int, z: Int) -> String): YardCopy {
            val kinds = LinkedHashMap<String, Short>()
            val cells = ShortArray((top - bottom + 1) * width * depth)
            var next = 0
            for (y in bottom..top) for (z in 0 until depth) for (x in 0 until width) {
                val kind = block(x, y, z)
                cells[next++] = kinds.getOrPut(kind) { kinds.size.toShort() }
            }
            return YardCopy(bottom, width, depth, kinds.keys.toList(), cells)
        }

        fun read(bytes: ByteArray): YardCopy = DataInputStream(GZIPInputStream(ByteArrayInputStream(bytes))).use { data ->
            val version = data.readByte().toInt()
            check(version == 1) { "a copy of a yard from a newer FemTowns ($version)" }
            val (bottom, width, depth) = List(3) { data.readInt() }
            val height = data.readInt()
            val kinds = List(data.readInt()) { data.readUTF() }
            YardCopy(bottom, width, depth, kinds, ShortArray(width * depth * height) { data.readShort() })
        }

        /** What goes back when the block that was there is gone. Ore doesn't come back, or a yard would be a mine that fills up again. */
        fun instead(kind: String): String = when {
            kind.substringBefore('[').endsWith("_ore") -> if ("deepslate" in kind) "minecraft:deepslate" else "minecraft:stone"
            kind.startsWith("minecraft:raw_") -> "minecraft:stone"
            else -> kind
        }
    }
}
