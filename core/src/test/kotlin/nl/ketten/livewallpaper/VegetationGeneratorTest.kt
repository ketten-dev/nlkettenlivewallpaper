package nl.ketten.livewallpaper

import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** REQ-06 and REQ-07 (unit part), and the contract of the vegetation mesh (SDD §6.2). */
class VegetationGeneratorTest {
    private val f = VegetationGenerator.FLOATS_PER_VERTEX

    private fun params(w: Int, h: Int, hud: HudPosition = HudPosition.LOW, day: Int = 20261217, season: Season = Season.SUMMER): VegetationParams {
        val pads = PcbGenerator().generate(w, h).layerPads.map { it.toList() }
        return VegetationParams(w, h, hud, day, Biome.LOW_VEGETATION, pads, season = season)
    }

    private fun all(l: VegetationLayer): FloatArray {
        val out = FloatArray(l.chunks.sumOf { it.vertices.size })
        var o = 0
        for (c in l.chunks) { c.vertices.copyInto(out, o); o += c.vertices.size }
        return out
    }

    @Test
    fun req07Deterministic() {
        val a = VegetationGenerator().generate(params(540, 1200))
        val b = VegetationGenerator().generate(params(540, 1200))
        for (i in DepthModel.LAYER_DEPTHS.indices) {
            assertContentEquals(all(a.layers[i]), all(b.layers[i]))
            assertEquals(a.layers[i].chunks.size, b.layers[i].chunks.size)
            for (c in a.layers[i].chunks.indices) assertContentEquals(a.layers[i].chunks[c].indices, b.layers[i].chunks[c].indices)
        }
    }

    @Test
    fun req07SameBaseOtherDay() {
        val a = VegetationGenerator().generate(params(540, 1200, day = 20261217))
        val b = VegetationGenerator().generate(params(540, 1200, day = 20261218))
        var differs = false
        for (i in DepthModel.LAYER_DEPTHS.indices) {
            val la = a.layers[i]
            val lb = b.layers[i]
            assertEquals(la.baseVertices, lb.baseVertices, "layer $i: base size")
            assertTrue(la.baseVertices > 0, "layer $i: no base")
            val va = all(la)
            val vb = all(lb)
            // The base looks the same every day; only how much it thickens later (floats 10 and 11) follows the day.
            for (q in 0 until la.baseVertices * f) {
                if (q % f == 10 || q % f == 11) continue
                assertEquals(va[q], vb[q], "layer $i: base differs per day at vertex ${q / f}, float ${q % f}")
            }
            if (!va.contentEquals(vb)) differs = true
        }
        assertTrue(differs, "a new day must grow differently")
    }

    @Test
    fun req06NoVegetationInFreeZones() {
        for ((w, h) in listOf(540 to 1200, 1080 to 2400, 906 to 1088, 400 to 640)) for (hud in HudPosition.values()) {
            val g = VegetationGenerator().generate(params(w, h, hud))
            val block = HudLayout.blockBounds(hud, w, h)
            for (li in DepthModel.LAYER_DEPTHS.indices) {
                val s = DepthModel.LAYER_DEPTHS[li]
                // Largest displacement of this layer, rounded up, plus the 2 art px of SDD §5.3.
                val mx = ceil((1f - s) * VegetationGenerator.MAX_DX * w) + 1f + VegetationGenerator.ZONE_MARGIN
                val my = ceil((1f - s) * VegetationGenerator.MAX_DY * h) + 1f + VegetationGenerator.ZONE_MARGIN
                val top = h * (1f - VegetationGenerator.TOP_MARGIN) - my
                val v = all(g.layers[li])
                var i = 0
                while (i < v.size) {
                    val x = v[i + 2] + v[i + 4] * v[i + 10]
                    val y = v[i + 3] + v[i + 5] * v[i + 10]
                    val inBlock = x > block[0] - mx && x < block[2] + mx && y > block[1] - my && y < block[3] + my
                    // The deepest layer (below tint 1) may grow behind the HUD.
                    if (li > 0) assertFalse(inBlock, "${w}x$h $hud layer $li: vertex ($x, $y) in the HUD zone")
                    assertTrue(y <= top + 1f, "${w}x$h $hud layer $li: vertex ($x, $y) in the status bar zone (top $top)")
                    i += f
                }
            }
        }
    }

    @Test
    fun meshContract() {
        for (season in Season.values()) meshContract(season)
    }

    /** SDD §6.4: winter is barer than summer, autumn in between; every season keeps the contract. */
    @Test
    fun seasonsChangeTheLeaves() {
        // Drawn vertices of the front layers: trunk tiles are the same in every season, the leaves are not.
        fun parts(s: Season): Int {
            val g = VegetationGenerator().generate(params(540, 1200, season = s))
            var n = 0
            for (li in DepthModel.MIDDLE..DepthModel.NEAR) {
                val v = all(g.layers[li])
                var i = 0
                while (i < v.size) { if (v[i + 20] > 0f) n++; i += VegetationGenerator.FLOATS_PER_VERTEX }
            }
            return n
        }
        val summer = parts(Season.SUMMER)
        val autumn = parts(Season.AUTUMN)
        val winter = parts(Season.WINTER)
        assertTrue(winter < autumn && autumn < summer, "leaf density summer $summer, autumn $autumn, winter $winter")
    }

    private fun meshContract(season: Season) {
        val p = params(540, 1200, season = season)
        val g = VegetationGenerator().generate(p)
        val ranges = arrayOf(0.1f..0.19f, 0.15f..0.35f, 0.2f..0.45f, 0.35f..0.95f, 0.45f..1f)
        for (li in DepthModel.LAYER_DEPTHS.indices) {
            val l = g.layers[li]
            assertTrue(l.vertexCount > 1000, "layer $li too empty: ${l.vertexCount}")
            for (c in l.chunks) {
                val n = c.vertices.size / f
                assertTrue(n <= 65535)
                assertTrue(c.indices.all { (it.toInt() and 0xffff) < n })
            }
            val v = all(l)
            val b = GrowthClock.LAYER_BASE[li]
            var i = 0
            var vi = 0
            while (i < v.size) {
                val t0 = v[i + 6]
                val t1 = v[i + 7]
                assertTrue(t0 in 0f..1f && t1 in 0f..1f && t0 <= t1, "layer $li: birth window $t0..$t1")
                if (vi < l.baseVertices) assertTrue(t1 <= b, "layer $li: base part born at $t1 > $b")
                else assertTrue(t1 > b || t0 > 0f || t1 == 0f, "layer $li: day part")
                val inten = v[i + 8]
                // Negative: amber accents of 1/3..1 (shaders/veg.frag).
                // Drawn parts (atlas region w > 0) carry a gain on their texels instead of an intensity.
                if (v[i + 20] > 0f) assertTrue(kotlin.math.abs(inten) in 0.3f..1.6f, "layer $li: drawn gain $inten")
                else if (inten < 0f) assertTrue(-inten in 0.3f..1f, "layer $li: amber ${-inten}")
                else assertTrue(inten in ranges[li], "layer $li: intensity $inten")
                assertTrue(v[i + 9] in 0f..1f)
                assertTrue(v[i + 10] >= 1f && v[i + 10] < 60f, "layer $li: thickening ${v[i + 10]}")
                assertTrue(v[i + 12] in 0f..1f)
                i += f
                vi++
            }
        }
    }

    @Test
    fun trunksThickenAndLedsStayClear() {
        val p = params(540, 1200)
        val led = listOf(162f, 56f, 16f, 378f, 56f, 16f)
        val g = VegetationGenerator().generate(p.copy(leds = led))
        // Some stems get clearly thicker by the evening. Drawn stems start at a minimum width (one dot), so
        // their factor counts from there.
        val v = all(g.layers[DepthModel.NEAR])
        var thick = 0
        var i = 0
        while (i < v.size) { if (v[i + 10] >= 1.5f) thick++; i += f }
        assertTrue(thick > 20, "no trunk thickening: $thick vertices")
        // Nothing of layer 3 inside the LED windows.
        i = 0
        while (i < v.size) {
            val x = v[i + 2] + v[i + 4] * v[i + 10]
            val y = v[i + 3] + v[i + 5] * v[i + 10]
            for (j in 0 until 2) {
                val dx = x - led[3 * j]
                val dy = y - led[3 * j + 1]
                assertTrue(dx * dx + dy * dy >= led[3 * j + 2] * led[3 * j + 2], "layer 3 vertex ($x, $y) covers LED $j")
            }
            i += f
        }
    }

    @Test
    fun growsUpToTheTopDuringTheDay() {
        val h = 1200
        val g = VegetationGenerator().generate(params(540, h))
        for (li in DepthModel.LAYER_DEPTHS.indices) {
            val base = g.layers[li].visibleTop(GrowthClock.LAYER_BASE[li])
            val full = g.layers[li].visibleTop(1f)
            assertTrue(full > base, "layer $li does not grow: base $base, full $full")
        }
        // The near layers frame the screen up to the top margin, as in the original artwork.
        assertTrue(g.layers[DepthModel.NEAR].visibleTop(1f) > 0.8f * h, "near layer stays low: ${g.layers[DepthModel.NEAR].visibleTop(1f)}")
        assertTrue(g.layers[DepthModel.MIDDLE].visibleTop(1f) > 0.8f * h, "middle layer stays low: ${g.layers[DepthModel.MIDDLE].visibleTop(1f)}")
    }
}
