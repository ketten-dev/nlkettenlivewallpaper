package nl.ketten.livewallpaper

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** REQ-11 and the depth model of SDD §5.2. */
class DepthModelTest {
    private val artW = 540
    private val artH = 1200

    @Test fun neutralHasNoShift() {
        assertEquals(0f, DepthModel.deltaX(artW, 0f, 0.5f))
        assertEquals(0f, DepthModel.deltaY(artH, 0f))
    }

    @Test fun deltaFollowsTheFormulaInWholeArtPixels() {
        // swipe fully right: (1 − 0.5)·0.04·540 = 10.8 -> 11
        assertEquals(11f, DepthModel.deltaX(artW, 0f, 1f))
        assertEquals(-11f, DepthModel.deltaX(artW, 0f, 0f)) // −10.8 -> −11
        // gyro fully right: 0.06·540 = 32.4 -> 32; together with swipe: 32.4 + 10.8 = 43.2 -> 43
        assertEquals(32f, DepthModel.deltaX(artW, 1f, 0.5f))
        assertEquals(43f, DepthModel.deltaX(artW, 1f, 1f))
        // vertical: 0.03·1200 = 36
        assertEquals(36f, DepthModel.deltaY(artH, 1f))
        assertEquals(-36f, DepthModel.deltaY(artH, -1f))
    }

    @Test fun inputsAreClamped() {
        assertEquals(DepthModel.deltaX(artW, 1f, 1f), DepthModel.deltaX(artW, 5f, 3f))
        assertEquals(0f, DepthModel.deltaX(artW, 0f, Float.NaN)) // launcher without offsets -> 0.5
    }

    @Test fun displacementPerElement() {
        val d = 40f
        // SDD §5.2 table: layer 1 = 0.85Δ, layer 2 = 0.35Δ, layer 3 = 0.05Δ, HUD = 0
        assertEquals(34f, DepthModel.displacement(0.15f, d))
        assertEquals(14f, DepthModel.displacement(0.65f, d))
        assertEquals(2f, DepthModel.displacement(0.95f, d))
        assertEquals(0f, DepthModel.displacement(DepthModel.HUD_DEPTH, d))
        assertEquals(36f, DepthModel.displacement(DepthModel.BOARD_FAR, d))
    }

    @Test fun plantFootMovesWithThePcbRowAtItsDepth() {
        // REQ-11: a foot at layer depth s_i and the PCB row at s_i use the same function, for every Δ.
        for (s in DepthModel.LAYER_DEPTHS) for (d in -60..60) {
            val foot = DepthModel.displacement(s, d.toFloat())
            val pcbRow = pcbVertexShift(s, d.toFloat())
            assertEquals(pcbRow, foot, "s=$s Δ=$d")
        }
    }

    @Test fun boardGeometry() {
        assertEquals(0f, DepthModel.boardY(DepthModel.BOARD_NEAR, artH))          // front edge = bottom of the screen
        assertEquals(0.9f * DepthModel.VP_Y * artH, DepthModel.boardY(DepthModel.BOARD_FAR, artH), 0.01f) // far edge just below the horizon
        // rows come closer together towards the horizon when they are evenly spaced in distance
        val ys = (0..5).map { DepthModel.boardY(1f / (1f + it), artH) }
        val gaps = ys.zipWithNext { a, b -> b - a }
        assertTrue(gaps.zipWithNext().all { (a, b) -> b < a }, gaps.toString())
    }

    /** What shaders/pcb.vert computes: floor((1 − s)·Δ + 0.5). */
    private fun pcbVertexShift(s: Float, delta: Float) = kotlin.math.floor((1f - s) * delta + 0.5f)
}
