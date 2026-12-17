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
    fun check(pm: Pixmap, spec: FrameSpec, pixelSize: Int, vegTop: Float = -1f, shadow: FloatArray = FloatArray(0)): List<String> {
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
                // REQ-06 (owner, 17-12-2026): plants grow through the HUD block, but behind every HUD element (the
                // shadow rectangles) they stay dark: no pixel there reaches the brightness of the text.
                var z = 0
                var firstZ = ""
                forShadow(shadow, w, h) { x, y ->
                    if (lit(rgb(x, y))) {
                        if (z == 0) firstZ = "(%d,%d)=#%06X".format(x, y, rgb(x, y))
                        z++
                    }
                }
                if (shadow.isEmpty()) failures += "REQ-06: no HUD shadow"
                if (z > 0) failures += "REQ-06: $z bright plant pixels behind the HUD text, first $firstZ"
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
    fun compareMotion(neutral: Pixmap, moved: Pixmap, spec: FrameSpec, pixelSize: Int, leds: FloatArray, ledRadius: Float, shadow: FloatArray = FloatArray(0)): List<String> {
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
        // Plants grow behind the HUD and move with the swipe, darkened in the shadow of every element; the text is
        // what may not move: inside the shadow rectangles the lit pixels (the text) must be the same.
        fun greenAt(p: java.nio.ByteBuffer, x: Int, y: Int) = p.get((y * w + x) * 4 + 1).toInt() and 255
        var hudDiff = 0
        // The relief of KETTEN (the first rectangle) follows the parallax on purpose (owner, 17-12-2026): there only
        // the face and its lit edge (tint 4 and 5, green above 0xC0) must stay put; the sides stay below that.
        forShadow(shadow, w, h, first = 1) { x, y -> if (textMoved(greenAt(a, x, y), greenAt(c, x, y))) hudDiff++ }
        forShadow(shadow, w, h, last = 1) { x, y -> if (faceMoved(greenAt(a, x, y), greenAt(c, x, y))) hudDiff++ }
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
    fun compareHudTop(open: Pixmap, locked: Pixmap, spec: FrameSpec, shadow: FloatArray): List<String> {
        val failures = ArrayList<String>()
        val c = spec.hud.center
        // Bottom-up pixmaps: a fraction f of the height from the top is row (1 − f)·h.
        fun rows(fromTop: Float, toTop: Float) = ((1f - toTop) * spec.height).toInt() until ((1f - fromTop) * spec.height).toInt()
        val x0 = (0.2f * spec.width).toInt()
        val x1 = (0.8f * spec.width).toInt()
        // Compare the lit shapes (text, logo) inside the shadow of what stays on the lock screen (logo, KETTEN,
        // subtitle, PREVIEW): the glow of the hidden lines and the plants no longer darkened by their shadow
        // change around them, but nothing that stays may move.
        fun green(pm: Pixmap, x: Int, y: Int) = (pm.getPixel(x, y) ushr 16) and 0xFF
        var stays = 0
        forShadow(shadow, spec.width, spec.height) { x, y -> if (textMoved(green(open, x, y), green(locked, x, y))) stays++ }
        fun diff(r: IntRange): Int {
            var n = 0
            for (y in r) for (x in x0 until x1) if (textMoved(green(open, x, y), green(locked, x, y))) n++
            return n
        }
        // The clock band: time, date and battery must be gone.
        val clock = diff(rows(1f - (c + 0.01f), 1f - (c - 0.09f)))
        if (stays > 0) failures += "REQ-24: $stays pixels of logo, subtitle or PREVIEW moved on the lock screen"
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

    /**
     * Text brightness: green above 0x80, between tint 2 (0x5A) and the text in tint 3 (0x94). Plants in the HUD
     * shadow stay far below it; the glow of moving plants next to the text cannot lift an edge pixel across it.
     */
    private fun lit(rgb: Int) = (rgb ushr 8) and 0xFF > 0x80

    /**
     * Text moved at a pixel: one frame shows text there (green above 0x80) and the other differs by more than the
     * glow of plants moving next to it can explain (0x20).
     */
    private fun textMoved(ga: Int, gb: Int) = maxOf(ga, gb) > 0x80 && kotlin.math.abs(ga - gb) > 0x20

    /** The face of KETTEN moved: one frame shows it (above 0xC0) and the other does not come near (more than 0x40 less). */
    private fun faceMoved(ga: Int, gb: Int) = maxOf(ga, gb) > 0xC0 && kotlin.math.abs(ga - gb) > 0x40

    /** Calls [f] for every pixel inside the HUD shadow rectangles (output px, row 0 = bottom). */
    /** Every pixel of shadow rectangles [first] until [last] (indices, last exclusive). */
    private inline fun forShadow(shadow: FloatArray, w: Int, h: Int, first: Int = 0, last: Int = Int.MAX_VALUE, f: (Int, Int) -> Unit) {
        var o = 4 * first
        while (o + 3 < shadow.size && o < 4L * last) {
            for (y in maxOf(0, shadow[o + 1].toInt()) until minOf(h, shadow[o + 3].toInt()))
                for (x in maxOf(0, shadow[o].toInt()) until minOf(w, shadow[o + 2].toInt())) f(x, y)
            o += 4
        }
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
