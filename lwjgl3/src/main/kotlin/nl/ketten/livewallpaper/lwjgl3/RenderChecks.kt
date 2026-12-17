package nl.ketten.livewallpaper.lwjgl3

import com.badlogic.gdx.graphics.Pixmap
import nl.ketten.livewallpaper.HudLayout
import nl.ketten.livewallpaper.Palette
import nl.ketten.livewallpaper.TestPattern
import kotlin.math.ceil
import kotlin.math.hypot

/**
 * Pixel checks for rendered frames (SDD §10, type R). The pixmap comes straight from the
 * framebuffer: row 0 is the bottom row, the same origin as the art-pixel grid.
 */
object RenderChecks {
    private val PALETTE_RGB = Palette.RGBA.map { it ushr 8 }.toSet()

    /**
     * Returns the failed checks; empty means the frame passes. [vegTop]: highest art row the vegetation reaches
     * in this frame (−1 without vegetation).
     */
    fun check(pm: Pixmap, spec: FrameSpec, pixelSize: Int, vegTop: Float = -1f): List<String> {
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
            // REQ-02: above the PCB and the vegetation, outside the HUD block, everything is pure black.
            val b = HudLayout.blockBounds(spec.hud, w, h)
            // + 4 art px: the glow of the palette pass reaches 2 art px beyond the plants.
            val pcbTop = maxOf((PCB_TOP * h).toInt(), (ceil(vegTop).toInt() + 4) * pixelSize)
            var bad = 0
            var first = ""
            for (y in pcbTop until h) for (x in 0 until w) {
                val inside = x >= b[0] && x < b[2] && y >= b[1] && y < b[3]
                if (!inside && rgb(x, y) != 0) {
                    if (bad == 0) first = "(%d,%d)=#%06X".format(x, y, rgb(x, y))
                    bad++
                }
            }
            if (bad > 0) failures += "REQ-02: $bad non-black pixels above the PCB and the vegetation outside the HUD block, first $first"
            if (spec.hudHidden) {
                // REQ-06: no vegetation in the HUD block plus a margin of 2 art pixels, apart from the deepest layer,
                // which stays below tint 1: only palette colours 0 and 1 there.
                val m = 2 * pixelSize
                val deep = Palette.RGBA[1] ushr 8
                var z = 0
                var firstZ = ""
                for (y in maxOf(0, b[1] - m) until minOf(h, b[3] + m)) for (x in maxOf(0, b[0] - m) until minOf(w, b[2] + m)) {
                    if (rgb(x, y) != 0 && rgb(x, y) != deep) {
                        if (z == 0) firstZ = "(%d,%d)=#%06X".format(x, y, rgb(x, y))
                        z++
                    }
                }
                if (z > 0) failures += "REQ-06: $z pixels brighter than tint 1 in the free zone, first $firstZ"
            }
        } else {
            // Exact tints k/5 must come out as solid palette colour k, without dither (SDD §4.2).
            val artW = (w + pixelSize - 1) / pixelSize
            val artH = (h + pixelSize - 1) / pixelSize
            val (ay0, ay1) = TestPattern.barRows(artH)
            for (k in 0..5) {
                val (ax0, ax1) = TestPattern.barColumns(artW, k)
                val expected = Palette.RGBA[k] ushr 8
                var bad = 0
                // The glow of the palette pass reaches 2 art px into a dark bar from bright neighbours.
                for (y in (ay0 + 2) * pixelSize until minOf((ay1 - 2) * pixelSize, h)) for (x in (ax0 + 2) * pixelSize until minOf((ax1 - 2) * pixelSize, w)) {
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
    fun compareMotion(neutral: Pixmap, moved: Pixmap, spec: FrameSpec, pixelSize: Int, leds: FloatArray, ledRadius: Float): List<String> {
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
        // The deepest vegetation layer (black and tint 1 only) grows behind the HUD and moves; the HUD itself is
        // drawn brighter, so only pixels above tint 1 in either frame count.
        val deep = Palette.RGBA[1] ushr 8
        fun dark(p: java.nio.ByteBuffer, i: Int): Boolean {
            val rgb = ((p.get(i).toInt() and 255) shl 16) or ((p.get(i + 1).toInt() and 255) shl 8) or (p.get(i + 2).toInt() and 255)
            return rgb == 0 || rgb == deep
        }
        val b = HudLayout.blockBounds(spec.hud, w, h)
        var hudDiff = 0
        for (y in b[1] until b[3]) for (x in b[0] until b[2]) {
            val i = (y * w + x) * 4
            if (dark(a, i) && dark(c, i)) continue
            if (!same(x, y)) hudDiff++
        }
        if (hudDiff > 0) failures += "REQ-11: HUD moved ($hudDiff pixels differ from the neutral frame)"
        var pcbDiff = 0
        for (y in 0 until (PCB_TOP * h).toInt()) for (x in 0 until w) if (!same(x, y)) pcbDiff++
        if (pcbDiff == 0) failures += "REQ-12: the PCB did not change (expected movement or LEDs off)"
        if (!spec.leds) {
            // SDD §6.2: switching the LEDs only changes things within reach of their light.
            val reach = (ledRadius + 3f) * pixelSize
            var far = 0
            var firstFar = ""
            for (y in 0 until h) for (x in 0 until w) {
                if (same(x, y)) continue
                val ax = (x + 0.5f)
                val ay = (y + 0.5f)
                val d0 = hypot(ax - leds[0] * pixelSize, ay - leds[1] * pixelSize)
                val d1 = hypot(ax - leds[2] * pixelSize, ay - leds[3] * pixelSize)
                if (minOf(d0, d1) > reach) {
                    if (far == 0) firstFar = "($x,$y)"
                    far++
                }
            }
            if (far > 0) failures += "LED light: $far changed pixels out of reach of the LEDs, first $firstFar"
        }
        return failures
    }

    /** REQ-07: pixel-identical. */
    /**
     * REQ-13: two frames with another wind time are identical on the PCB, the bottom 18 % of the screen where the
     * board and the plant feet are, and differ somewhere above it (the wind does blow).
     */
    fun compareWind(a: Pixmap, b: Pixmap, spec: FrameSpec): List<String> {
        val failures = ArrayList<String>()
        val pcbRows = (spec.height * 0.18f).toInt()
        var board = 0
        var above = 0
        for (y in 0 until spec.height) for (x in 0 until spec.width) {
            if (a.getPixel(x, y) == b.getPixel(x, y)) continue
            // Pixmaps from the framebuffer are bottom-up: row 0 is the bottom of the screen.
            if (y < pcbRows) board++ else above++
        }
        if (board > 0) failures += "REQ-13: $board pixels of the PCB area moved with the wind"
        if (above == 0) failures += "REQ-13: nothing moved in the wind"
        return failures
    }

    /**
     * REQ-23 / REQ-24: [open] shows the clock, the PREVIEW label and the contact line; [locked] hides the clock lines.
     * The logo, the subtitle and the PREVIEW label stay where they are (no jump), and the clock area did change.
     */
    fun compareHudTop(open: Pixmap, locked: Pixmap, spec: FrameSpec): List<String> {
        val failures = ArrayList<String>()
        val c = spec.hud.center
        // Bottom-up pixmaps: a fraction f of the height from the top is row (1 − f)·h.
        fun rows(fromTop: Float, toTop: Float) = ((1f - toTop) * spec.height).toInt() until ((1f - fromTop) * spec.height).toInt()
        val x0 = (0.2f * spec.width).toInt()
        val x1 = (0.8f * spec.width).toInt()
        // Compare the lit shapes (text, logo), not the soft glow: the glow of the hidden clock lines spreads a few
        // levels into the rest of the block, but nothing may move.
        fun lit(pm: Pixmap, x: Int, y: Int) = (pm.getPixel(x, y) ushr 16) and 0xFF > 0x60
        fun diff(r: IntRange): Int {
            var n = 0
            for (y in r) for (x in x0 until x1) if (lit(open, x, y) != lit(locked, x, y)) n++
            return n
        }
        // Logo and subtitle: from the top of the block down to 0.02h above its centre.
        val top = diff(rows(1f - (c + 0.13f), 1f - (c + 0.02f)))
        val clock = diff(rows(1f - (c + 0.01f), 1f - (c - 0.09f)))
        val label = diff(rows(1f - (c - 0.116f), 1f - (c - 0.13f)))
        if (top > 0) failures += "REQ-24: $top pixels of logo and subtitle moved on the lock screen"
        if (label > 0) failures += "REQ-23: the PREVIEW label changed on the lock screen ($label pixels)"
        if (clock == 0) failures += "REQ-24: the clock did not disappear on the lock screen"
        if (brightPixels(open, rows(1f - (c - 0.116f), 1f - (c - 0.13f)), x0, x1) < 20) failures += "REQ-23: no PREVIEW label"
        return failures
    }

    /** Pixels whose green channel is clearly lit (text in tint 3 or 4, not the glow around it). */
    private fun brightPixels(pm: Pixmap, r: IntRange, x0: Int, x1: Int): Int {
        var n = 0
        for (y in r) for (x in x0 until x1) if ((pm.getPixel(x, y) ushr 16) and 0xFF > 0x60) n++
        return n
    }

    fun compareSame(a: Pixmap, b: Pixmap): List<String> {
        if (a.width != b.width || a.height != b.height) return listOf("REQ-07: size differs")
        val pa = a.pixels
        val pb = b.pixels
        var diff = 0
        for (i in 0 until a.width * a.height * 4) if (pa.get(i) != pb.get(i)) diff++
        return if (diff == 0) emptyList() else listOf("REQ-07: $diff bytes differ from the same input")
    }

    /** Non-black pixels above the PCB: how much vegetation there is. */
    fun coverage(pm: Pixmap): Int {
        val buf = pm.pixels
        var n = 0
        for (y in (PCB_TOP * pm.height).toInt() until pm.height) for (x in 0 until pm.width) {
            val i = (y * pm.width + x) * 4
            if (buf.get(i).toInt() != 0 || buf.get(i + 1).toInt() != 0 || buf.get(i + 2).toInt() != 0) n++
        }
        return n
    }

    /** Highest point the PCB can reach: far edge 0.18h plus the largest upward tilt 0.03h, with margin. */
    private const val PCB_TOP = 0.24f
}
