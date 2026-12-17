package nl.ketten.livewallpaper

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PcbGeneratorTest {
    private val f = PcbGenerator.FLOATS_PER_VERTEX

    @Test fun deterministic() {
        // REQ-07 for the board: same input, same geometry.
        val a = PcbGenerator().generate(540, 1200)
        val b = PcbGenerator().generate(540, 1200)
        assertContentEquals(a.vertices, b.vertices)
        assertContentEquals(a.indices, b.indices)
    }

    @Test fun fitsInShortIndicesOnEveryFormat() {
        for ((w, h) in listOf(1080 to 2400, 540 to 1200, 270 to 600, 1812 to 2176, 400 to 640)) {
            val g = PcbGenerator().generate(w, h)
            val vertices = g.vertices.size / f
            assertTrue(vertices in 100..65535, "$w x $h: $vertices vertices")
            assertEquals(0, g.indices.size % 6)
            assertTrue(g.indices.all { (it.toInt() and 0xFFFF) < vertices })
        }
    }

    @Test fun everythingLiesOnTheBoard() {
        val g = PcbGenerator().generate(540, 1200)
        for (i in g.vertices.indices step f) {
            val s = g.vertices[i + 2]
            assertTrue(s in DepthModel.BOARD_FAR - 1e-4f..DepthModel.BOARD_NEAR + 1e-4f, "depth $s")
            assertEquals(0f, g.vertices[i + 1]) // anchors lie in the board plane (front-plane y = 0)
        }
    }

    @Test fun onlyExactTints() {
        val g = PcbGenerator().generate(540, 1200)
        val allowed = (1..3).map { Palette.tint(it) }.toSet()
        for (i in g.vertices.indices step f) assertTrue(g.vertices[i + 5] in allowed)
    }

    @Test fun padsForEveryLayer() {
        val g = PcbGenerator().generate(540, 1200)
        assertEquals(DepthModel.LAYER_DEPTHS.size, g.layerPads.size)
        // The near layer spans at least the screen width with pads at most 0.09w apart.
        val near = g.layerPads[2]
        assertTrue(near.size >= 12, "near layer has ${near.size} pads")
        assertTrue(near.first() < 0f && near.last() > 540f)
    }
}
