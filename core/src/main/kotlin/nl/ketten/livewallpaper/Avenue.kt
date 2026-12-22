package nl.ketten.livewallpaper

import kotlin.math.ln

/**
 * The plan of the BioLight avenue, shared by the board and the plants: rows of trees on both sides of a straight
 * path towards one vanishing point. A tree in row `s` stands at ±[COLUMNS]·w in the front plane and is
 * [TREE_HEIGHT]·h tall there, so everything about it scales with `s`. Every tree has a BioLight at its foot, fed by
 * a trace that branches off the main bus in the middle of the path.
 */
object Avenue {
    /** Front-plane distance of the tree columns from the middle, as fractions of the width; the first lines the path. */
    val COLUMNS = floatArrayOf(0.46f, 0.92f, 1.45f, 2.05f, 2.8f, 3.7f)

    /** Height of a full-grown tree above the vanishing point in the front plane, as a fraction of the screen height. */
    const val TREE_HEIGHT = 1.02f

    /** Seconds for an energy pulse to run along the board and up into the last tree. */
    const val PULSE_PERIOD = 9.0

    /** Where depth [s] lies on the way of the pulse: 0 at the front edge, 1 at the far edge of the board. */
    fun pulseAt(s: Float): Float = (-ln(s.toDouble()) / LN10).toFloat()

    /** Position of the pulse after [time] seconds: −0.2 … 2.2, on the scale of [pulseAt]. */
    fun pulse(time: Double): Float = (time / PULSE_PERIOD % 1.0 * 2.4 - 0.2).toFloat()

    private const val LN10 = 2.302585092994046
}
