package nl.ketten.livewallpaper

import kotlin.math.ceil
import kotlin.math.floor

/** HUD block geometry (SDD §5.3). Pure functions; coordinates have their origin at the bottom left. */
object HudLayout {
    const val BLOCK_WIDTH = 0.70f
    const val BLOCK_HEIGHT = 0.26f

    /** Block bounds in pixels of a w×h image: [x0, y0, x1, y1), rounded outward. */
    fun blockBounds(position: HudPosition, w: Int, h: Int): IntArray {
        val x0 = floor((0.5f - BLOCK_WIDTH / 2f) * w).toInt()
        val x1 = ceil((0.5f + BLOCK_WIDTH / 2f) * w).toInt()
        val y0 = floor((position.center - BLOCK_HEIGHT / 2f) * h).toInt()
        val y1 = ceil((position.center + BLOCK_HEIGHT / 2f) * h).toInt()
        return intArrayOf(x0.coerceAtLeast(0), y0.coerceAtLeast(0), x1.coerceAtMost(w), y1.coerceAtMost(h))
    }
}
