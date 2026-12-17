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
        for (i in 0..2) {
            assertEquals(GrowthClock.LAYER_BASE[i], GrowthClock.layerVisible(0f, i), 1e-6f)
            assertEquals(GrowthClock.LAYER_BASE[i], GrowthClock.layerVisible(GrowthClock.LAYER_START[i], i), 1e-6f)
            assertEquals(1f, GrowthClock.layerVisible(GrowthClock.LAYER_END[i], i), 1e-6f)
            assertEquals(1f, GrowthClock.layerVisible(1f, i), 1e-6f)
        }
        // Midway through its window a layer has grown half of what is not the base.
        assertEquals(0.30f + 0.70f * 0.5f, GrowthClock.layerVisible(0.175f, 0), 1e-5f)
        // Monotonic in g, and the far layer is always at least as far along as the nearer ones.
        var g = 0f
        val last = FloatArray(3)
        while (g <= 1f) {
            for (i in 0..2) {
                val v = GrowthClock.layerVisible(g, i)
                assertTrue(v >= last[i] - 1e-6f)
                last[i] = v
            }
            val p = FloatArray(3) { ((GrowthClock.layerVisible(g, it) - GrowthClock.LAYER_BASE[it]) / (1f - GrowthClock.LAYER_BASE[it])) }
            assertTrue(p[0] >= p[1] - 1e-6f && p[1] >= p[2] - 1e-6f, "order 1 → 2 → 3 broken at g = $g")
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
