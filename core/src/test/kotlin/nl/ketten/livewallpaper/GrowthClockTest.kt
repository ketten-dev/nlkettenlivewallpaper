package nl.ketten.livewallpaper

import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** REQ-04 and REQ-05 (unit part). */
class GrowthClockTest {
    private fun g(h: Int, m: Int) = GrowthClock.growth(h * 60f + m)

    @Test
    fun req04KeyTimes() {
        assertEquals(0f, g(7, 0), 1e-6f)
        assertEquals(0.5f, g(14, 30), 1e-6f)
        assertEquals(1f, g(22, 0), 1e-6f)
        assertEquals(0.5f, g(2, 30), 1e-6f)
        assertEquals(0.5f, GrowthClock.growth(LocalDateTime.of(2026, 12, 17, 14, 30)), 1e-6f)
    }

    @Test
    fun req04Continuous() {
        // Around 07:00, 22:00 and midnight, and everywhere else: a step of one second changes g by little.
        var prev = GrowthClock.growth(0f)
        var m = 0f
        while (m < 1440f) {
            m += 1f / 60f
            val cur = GrowthClock.growth(m)
            assertTrue(abs(cur - prev) < 1e-3f, "jump at minute $m: $prev → $cur")
            prev = cur
        }
        assertEquals(GrowthClock.growth(1439.999f), GrowthClock.growth(0f), 1e-4f)
        assertTrue(GrowthClock.growth(-30f) in 0f..1f)
    }

    @Test
    fun req05LayerPhasing() {
        for (i in GrowthClock.LAYER_BASE.indices) {
            assertEquals(GrowthClock.LAYER_BASE[i], GrowthClock.layerVisible(0f, i), 1e-6f)
            assertEquals(GrowthClock.LAYER_BASE[i], GrowthClock.layerVisible(GrowthClock.LAYER_START[i], i), 1e-6f)
            assertEquals(1f, GrowthClock.layerVisible(GrowthClock.LAYER_END[i], i), 1e-6f)
            assertEquals(1f, GrowthClock.layerVisible(1f, i), 1e-6f)
        }
        // Midway through its window a layer has grown half of what is not the base.
        val mid = 0.5f * (GrowthClock.LAYER_START[0] + GrowthClock.LAYER_END[0])
        assertEquals(GrowthClock.LAYER_BASE[0] + (1f - GrowthClock.LAYER_BASE[0]) * 0.5f, GrowthClock.layerVisible(mid, 0), 1e-5f)
        // Monotonic in g, and the far layer is always at least as far along as the nearer ones.
        var g = 0f
        val n = GrowthClock.LAYER_BASE.size
        val last = FloatArray(n)
        while (g <= 1f) {
            for (i in GrowthClock.LAYER_BASE.indices) {
                val v = GrowthClock.layerVisible(g, i)
                assertTrue(v >= last[i] - 1e-6f)
                last[i] = v
            }
            val p = FloatArray(n) { ((GrowthClock.layerVisible(g, it) - GrowthClock.LAYER_BASE[it]) / (1f - GrowthClock.LAYER_BASE[it])) }
            for (i in 0 until n - 1) assertTrue(p[i] >= p[i + 1] - 1e-6f, "order back → front broken at g = $g, layer $i")
            g += 0.01f
        }
    }

    @Test
    fun dayKeyChangesAt0700() {
        assertEquals(20261217, GrowthClock.dayKey(LocalDateTime.of(2026, 12, 18, 2, 0)))
        assertEquals(20261217, GrowthClock.dayKey(LocalDateTime.of(2026, 12, 18, 6, 59)))
        assertEquals(20261218, GrowthClock.dayKey(LocalDateTime.of(2026, 12, 18, 7, 0)))
        assertEquals(20261231, GrowthClock.dayKey(LocalDateTime.of(2027, 1, 1, 3, 0)))
    }
}
