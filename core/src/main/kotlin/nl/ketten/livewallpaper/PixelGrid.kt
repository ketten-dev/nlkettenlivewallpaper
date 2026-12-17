package nl.ketten.livewallpaper

import kotlin.math.roundToInt

/** Art-pixel grid (SDD §4.3). Pure functions. */
object PixelGrid {
    /** pixel_size AUTO = clamp(round(density / 1.25), 1, 4), with density as Android's dp scale. */
    fun autoPixelSize(density: Float): Int = (density / 1.25f).roundToInt().coerceIn(1, 4)

    /** FBO size in art pixels: ceil(screen / pixelSize). */
    fun artSize(screen: Int, pixelSize: Int): Int = (screen + pixelSize - 1) / pixelSize
}
