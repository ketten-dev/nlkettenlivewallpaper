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
        for ((w, h) in listOf(1080 to 2400, 540 to 1200, 270 to 600, 1812 to 2176, 453 to 544, 1600 to 2560, 400 to 640)) {
            val g = PcbGenerator().generate(w, h)
            val vertices = g.vertices.size / f
            assertTrue(vertices in 500..65535, "$w x $h: $vertices vertices")
            assertEquals(0, g.indices.size % 3)
            assertTrue(g.indices.all { (it.toInt() and 0xFFFF) < vertices })
        }
    }

    @Test fun everythingLiesOnTheBoard() {
        val g = PcbGenerator().generate(540, 1200)
        for (i in g.vertices.indices step f) {
            val s = g.vertices[i + 2]
            // Square caps may reach a hair in front of the bottom edge.
            assertTrue(s in DepthModel.BOARD_FAR - 1e-3f..1.05f, "depth $s")
            assertTrue(g.vertices[i + 1] >= 0f) // anchors lie on the board or above it (component bodies)
        }
    }

    @Test fun substrateIsALightGradient() {
        val g = PcbGenerator().generate(540, 1200)
        val near = g.vertices[5]
        val far = g.vertices[2 * f + 5]
        assertEquals(PcbGenerator.SUBSTRATE_NEAR, near)
        assertEquals(0f, far)
        assertTrue(near < Palette.tint(1), "substrate must stay under tint 1 so traces stand out")
    }

    @Test fun everythingElseHasExactTints() {
        // Copper, silkscreen and drill holes are exact tints k/5, so they are never dithered (SDD §4.2).
        val g = PcbGenerator().generate(540, 1200)
        val allowed = (0..4).map { Palette.tint(it) }.toSet()
        val allowedAll = (0..5).map { Palette.tint(it) }.toSet()
        for (i in PcbGenerator.SUBSTRATE_VERTICES * f until g.vertices.size step f) {
            if (i / f in g.glowVertices || i / f in g.haloVertices) continue
            assertTrue(g.vertices[i + 5] in allowedAll)
        }
        // Tint 5 (Rijpwit) is used sparingly: only the lit LEDs.
        val ledOnVertices = g.indices.copyOfRange(g.parts[PcbGeometry.LED_ON], g.parts[PcbGeometry.LED_OFF]).map { it.toInt() and 0xFFFF }.toSet()
        for (i in PcbGenerator.SUBSTRATE_VERTICES * f until g.vertices.size step f) {
            if (g.vertices[i + 5] == Palette.tint(5)) assertTrue(i / f in ledOnVertices, "tint 5 outside the lit LEDs")
        }
        assertTrue(allowed.size == 5)
    }

    @Test fun drillHolesExist() {
        val g = PcbGenerator().generate(540, 1200)
        var holeVertices = 0
        for (i in PcbGenerator.SUBSTRATE_VERTICES * f until g.vertices.size step f) if (g.vertices[i + 5] == 0f) holeVertices++
        assertTrue(holeVertices >= 12 * 20, "only ${holeVertices / 12} drill holes")
    }

    @Test fun componentsWithReliefUpFront() {
        val g = PcbGenerator().generate(540, 1200)
        var raised = 0
        var tall = 0f
        for (i in g.vertices.indices step f) if (g.vertices[i + 1] > 0f) {
            raised++
            tall = maxOf(tall, g.vertices[i + 1])
        }
        assertTrue(raised > 500, "only $raised raised vertices")
        assertTrue(tall in 10f..25f, "tallest part $tall")
        // The eye-catchers stand in front of plant layer 2, so there is a front part to draw after that layer.
        assertTrue(g.frontIndexStart in 1 until g.indices.size)
        assertEquals(0, g.frontIndexStart % 3)
    }

    @Test fun twoLedsWithGlowAndAnOffState() {
        val g = PcbGenerator().generate(540, 1200)
        val p = g.parts
        assertTrue(p[PcbGeometry.BACK] > p[PcbGeometry.GLOW], "no glow")
        assertTrue(p[PcbGeometry.LED_OFF] > p[PcbGeometry.LED_ON], "no lit LEDs")
        assertTrue(p[PcbGeometry.HALO] > p[PcbGeometry.LED_OFF], "no unlit LEDs")
        assertTrue(p[PcbGeometry.END] > p[PcbGeometry.HALO], "no halo")
        assertEquals(p[PcbGeometry.LED_OFF] - p[PcbGeometry.LED_ON], p[PcbGeometry.HALO] - p[PcbGeometry.LED_OFF])
        // Two light sources for the plants of phase 4, left and right of the centre.
        assertEquals(6, g.ledPositions.size)
        assertTrue(g.ledPositions[0] < 270f && g.ledPositions[3] > 270f)
        assertTrue(g.haloVertices.all { g.vertices[it * f + 5] <= PcbGenerator.LED_HALO })
        assertEquals(g.indices.size, p[PcbGeometry.END])
        // Two glows: centre at LED_GLOW, the rim at 0, never more than the glow intensity.
        val centres = g.glowVertices.count { g.vertices[it * f + 5] == PcbGenerator.LED_GLOW }
        assertEquals(2, centres)
        assertTrue(g.glowVertices.all { g.vertices[it * f + 5] <= PcbGenerator.LED_GLOW })
    }

    @Test fun padsForEveryLayer() {
        val w = 540
        val g = PcbGenerator().generate(w, 1200)
        assertEquals(DepthModel.LAYER_DEPTHS.size, g.layerPads.size)
        for ((i, pads) in g.layerPads.withIndex()) {
            assertTrue(pads.size >= 8, "layer $i has ${pads.size} pads")
            assertTrue(pads.toList() == pads.sorted(), "layer $i pads not sorted")
        }
        val near = g.layerPads[DepthModel.NEAR]
        assertTrue(near.first() < 0.15f * w && near.last() > 0.85f * w)
    }
}
