package dev.femtowns.plugin.buildings

import kotlin.math.abs
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PostTest {
    @Test
    fun `everyone stands inside their own building and looks at the camp`() {
        for (post in Post.entries) {
            val (x, z) = post.spot()
            val (frontX, frontZ) = post.front()
            assertEquals(post.plot, Plot.at(floor(x).toInt(), floor(z).toInt()), post.name)
            assertEquals(1, abs(frontX) + abs(frontZ), "One step ahead")
            assertTrue(abs(x + frontX * 5) + abs(z + frontZ * 5) < abs(x) + abs(z), "$post looks away from the camp")
            assertEquals(post, Post.of(post.role))
        }
    }

    @Test
    fun `they stand where the design has room`() {
        assertEquals(-7.5 to -24.5, Post.SMITH.spot())
        assertEquals(7.5 to -23.5, Post.STABLEHAND.spot())
        assertEquals(-25.5 to -6.5, Post.EXPLORER.spot())
        // In the middle of two blocks, and next to each other.
        assertEquals(listOf(11.0 to -26.0, 8.0 to -26.0, 5.0 to -26.0), listOf(Post.STALL_1, Post.STALL_2, Post.STALL_3).map(Post::spot))
    }
}
