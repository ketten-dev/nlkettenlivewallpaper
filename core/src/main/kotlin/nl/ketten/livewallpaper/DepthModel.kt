package nl.ketten.livewallpaper

import kotlin.math.floor

/**
 * One projection for everything that moves (SDD §5.2). Pure functions, in art pixels, origin bottom left.
 *
 *   Δ   = rounded( horizonX·0.06w + (homeOffsetX − 0.5)·0.04w , horizonY·0.03h )
 *   VP  = VP0 + Δ
 *   screen(p0, s) = VP + (p0 − VP)·s   ⇒   displacement(s) = (1 − s)·Δ
 *
 * The PCB shader (shaders/pcb.vert) uses the same formula per vertex, with the same rounding
 * (floor(x + 0.5)), so a plant foot at depth s moves exactly as far as the PCB row at s (REQ-11).
 */
object DepthModel {
    /** Neutral vanishing point as fractions of the screen (SDD §5.1). */
    const val VP_X = 0.5f
    const val VP_Y = 0.30f

    /**
     * Depth factors of the vegetation layers, back to front (SDD §5.2): the four far rows of the [Avenue]
     * (0 deepest), the middle layer 4 and the near layer 5. Each step is about 1.5×, so the depth reads evenly.
     */
    val LAYER_DEPTHS = floatArrayOf(0.12f, 0.17f, 0.25f, 0.38f, 0.65f, 0.8f)

    /**
     * Screen positions (fractions of the width) of the two main trunks of the near layer. The near layer stands at
     * the depth of the LEDs, so the trunks rise from the board beside them; PCB traces run to their feet.
     */
    val HERO_FEET = floatArrayOf(0.13f, 0.87f)

    /** The middle and near layer; the PCB bodies and the LEDs are drawn between and before them. */
    const val MIDDLE = 4
    const val NEAR = 5

    /** The PCB runs from the bottom edge (s = 1) to its far edge (s = 0.10). */
    const val BOARD_NEAR = 1.0f
    const val BOARD_FAR = 0.10f

    /** HUD and logo lie in the screen plane: s = 1, so they never move. */
    const val HUD_DEPTH = 1.0f

    /** Δx in whole art pixels. horizonX in −1..1 (gyro, 0 when off), homeOffsetX in 0..1 (launcher swipe). */
    fun deltaX(artW: Int, horizonX: Float, homeOffsetX: Float): Float {
        val hx = horizonX.coerceIn(-1f, 1f)
        val home = if (homeOffsetX.isNaN()) 0.5f else homeOffsetX.coerceIn(0f, 1f)
        return roundHalfUp(hx * 0.06f * artW + (home - 0.5f) * 0.04f * artW)
    }

    /** Δy in whole art pixels. */
    fun deltaY(artH: Int, horizonY: Float): Float = roundHalfUp(horizonY.coerceIn(-1f, 1f) * 0.03f * artH)

    /** Displacement of something at depth [s], in whole art pixels. Same rounding as pcb.vert. */
    fun displacement(s: Float, delta: Float): Float = roundHalfUp((1f - s) * delta)

    /** Screen position (without Δ) of a front-plane coordinate [p0] at depth [s]. */
    fun project(p0: Float, s: Float, vp: Float): Float = vp + (p0 - vp) * s

    /** Screen y (without Δ) of the PCB at depth [s]; the board's front edge is the bottom of the screen. */
    fun boardY(s: Float, artH: Int): Float = project(0f, s, VP_Y * artH)

    fun roundHalfUp(x: Float): Float = floor(x + 0.5f)
}
