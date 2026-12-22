package nl.ketten.livewallpaper

import kotlin.math.abs

/** The lamps you can tap: the two LEDs at the front and the avenue with its dome. Which are out, and how bright each burns now. */
class LedLights {
    /** Bit 0 = left out, bit 1 = right out, bit 2 = the avenue out. */
    var out = 0

    /** How far the light has climbed from the LED through the plants on its side, or into the avenue (index 2), 0..1. */
    val climb = FloatArray(3) { 1f }

    /** Brightness of the LED itself, 0..1: first on, last out. */
    val level = FloatArray(2) { 1f }

    private fun target(i: Int) = if (out shr i and 1 == 0) 1f else 0f

    /** True while a lamp is fading. */
    val fading get() = climb[0] != target(0) || climb[1] != target(1) || climb[AVENUE] != target(AVENUE)

    /**
     * Light of avenue row [layer] (0 = farthest … 3 = nearest) or of the dome (−1), 0..1: switched on, it runs from
     * the viewer into the distance and the dome comes last.
     */
    fun avenue(layer: Int): Float = (climb[AVENUE] * 5f - (3 - layer)).coerceIn(0f, 1f)

    fun step(dt: Float) {
        for (i in climb.indices) {
            val t = target(i)
            val d = dt / (if (i == AVENUE) AVENUE_SECONDS else FADE_SECONDS)
            climb[i] = if (climb[i] < t) minOf(t, climb[i] + d) else maxOf(t, climb[i] - d)
            if (i < level.size) level[i] = minOf(1f, 5f * climb[i])
        }
    }

    /** No fade: at the start and for exported frames. */
    fun snap() {
        for (i in climb.indices) { climb[i] = target(i); if (i < level.size) level[i] = climb[i] }
    }

    companion object {
        const val AVENUE = 2
        const val FADE_SECONDS = 1.1f
        const val AVENUE_SECONDS = 1.5f

        /**
         * The lamp that a tap at ([x], [y]) means, or −1. [points]: x0 y0 x1 y1, row 0 = bottom. The area around the
         * lens reaches a little further up than down: the launcher's dock often lies over the lens itself.
         */
        fun hit(x: Float, y: Float, points: FloatArray, w: Int, h: Int): Int {
            var best = -1
            for (i in 0 until points.size / 2) {
                val dx = abs(x - points[2 * i])
                val dy = y - points[2 * i + 1]
                if (dx > 0.12f * w || dy < -0.07f * h || dy > 0.13f * h) continue
                if (best < 0 || dx < abs(x - points[2 * best])) best = i
            }
            // The dome stands on the horizon in the middle.
            if (best < 0 && abs(x - DepthModel.VP_X * w) < 0.18f * w && y > (DepthModel.VP_Y - 0.04f) * h && y < (DepthModel.VP_Y + 0.1f) * h) return AVENUE
            return best
        }
    }
}
