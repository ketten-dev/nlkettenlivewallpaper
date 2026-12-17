package nl.ketten.livewallpaper.lwjgl3

import com.badlogic.gdx.graphics.Pixmap
import nl.ketten.livewallpaper.HudLayout
import nl.ketten.livewallpaper.Palette
import nl.ketten.livewallpaper.TestPattern

/**
 * Pixel checks for rendered frames (SDD §10, type R). The pixmap comes straight from the
 * framebuffer: row 0 is the bottom row, the same origin as the art-pixel grid.
 */
object RenderChecks {
    private val PALETTE_RGB = Palette.RGBA.map { it ushr 8 }.toSet()

    /** Returns the failed checks; empty means the frame passes. */
    fun check(pm: Pixmap, spec: FrameSpec, pixelSize: Int): List<String> {
        val w = pm.width
        val h = pm.height
        val buf = pm.pixels
        fun rgb(x: Int, y: Int): Int {
            val i = (y * w + x) * 4
            return ((buf.get(i).toInt() and 0xFF) shl 16) or ((buf.get(i + 1).toInt() and 0xFF) shl 8) or (buf.get(i + 2).toInt() and 0xFF)
        }

        val failures = ArrayList<String>()

        // REQ-01: every pixel is one of the six palette colours.
        run {
            var bad = 0
            var first = ""
            for (y in 0 until h) for (x in 0 until w) {
                val c = rgb(x, y)
                if (c !in PALETTE_RGB) {
                    if (bad == 0) first = "(%d,%d)=#%06X".format(x, y, c)
                    bad++
                }
            }
            if (bad > 0) failures += "REQ-01: $bad pixels outside the palette, first $first"
        }

        // REQ-03: art pixels are exactly p×p, anchored at the bottom left.
        run {
            var bad = 0
            var first = ""
            for (y in 0 until h) for (x in 0 until w) {
                val ox = x / pixelSize * pixelSize
                val oy = y / pixelSize * pixelSize
                if (rgb(x, y) != rgb(ox, oy)) {
                    if (bad == 0) first = "($x,$y) differs from block origin ($ox,$oy)"
                    bad++
                }
            }
            if (bad > 0) failures += "REQ-03: $bad pixels break a ${pixelSize}x$pixelSize block, first $first"
        }

        if (!spec.pattern) {
            // REQ-02 (no vegetation yet): above the PCB and outside the HUD block everything is pure black.
            val b = HudLayout.blockBounds(spec.hud, w, h)
            val pcbTop = (PCB_TOP * h).toInt()
            var bad = 0
            var first = ""
            for (y in pcbTop until h) for (x in 0 until w) {
                val inside = x >= b[0] && x < b[2] && y >= b[1] && y < b[3]
                if (!inside && rgb(x, y) != 0) {
                    if (bad == 0) first = "(%d,%d)=#%06X".format(x, y, rgb(x, y))
                    bad++
                }
            }
            if (bad > 0) failures += "REQ-02: $bad non-black pixels above the PCB outside the HUD block, first $first"
        } else {
            // Exact tints k/5 must come out as solid palette colour k, without dither (SDD §4.2).
            val artW = (w + pixelSize - 1) / pixelSize
            val artH = (h + pixelSize - 1) / pixelSize
            val (ay0, ay1) = TestPattern.barRows(artH)
            for (k in 0..5) {
                val (ax0, ax1) = TestPattern.barColumns(artW, k)
                val expected = Palette.RGBA[k] ushr 8
                var bad = 0
                for (y in ay0 * pixelSize until minOf(ay1 * pixelSize, h)) for (x in ax0 * pixelSize until minOf(ax1 * pixelSize, w)) {
                    if (rgb(x, y) != expected) bad++
                }
                if (bad > 0) failures += "tint $k: $bad pixels in the solid bar are not palette colour $k"
            }
        }
        return failures
    }

    /**
     * REQ-11/-12: compared with the neutral frame, the HUD block is pixel-identical (s = 1, no
     * displacement) and the PCB has moved.
     */
    fun compareMotion(neutral: Pixmap, moved: Pixmap, spec: FrameSpec): List<String> {
        val failures = ArrayList<String>()
        if (neutral.width != moved.width || neutral.height != moved.height) return listOf("size differs from the neutral frame")
        val w = moved.width
        val h = moved.height
        val a = neutral.pixels
        val c = moved.pixels
        fun same(x: Int, y: Int): Boolean {
            val i = (y * w + x) * 4
            return a.get(i) == c.get(i) && a.get(i + 1) == c.get(i + 1) && a.get(i + 2) == c.get(i + 2)
        }
        val b = HudLayout.blockBounds(spec.hud, w, h)
        var hudDiff = 0
        for (y in b[1] until b[3]) for (x in b[0] until b[2]) if (!same(x, y)) hudDiff++
        if (hudDiff > 0) failures += "REQ-11: HUD moved ($hudDiff pixels differ from the neutral frame)"
        var pcbDiff = 0
        for (y in 0 until (PCB_TOP * h).toInt()) for (x in 0 until w) if (!same(x, y)) pcbDiff++
        if (pcbDiff == 0) failures += "REQ-12: the PCB did not change (expected movement or LEDs off)"
        return failures
    }

    /** Highest point the PCB can reach: far edge 0.18h plus the largest upward tilt 0.03h, with margin. */
    private const val PCB_TOP = 0.24f
}
