package nl.ketten.livewallpaper

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ParticleSystemTest {
    private val hud = HudLayout.blockBounds(HudPosition.LOW, 540, 1200)
    private val leaves = FloatArray(16) { 0.1f }

    private fun quads(season: Season, mode: TimeMode, steps: Int = 0): FloatArray {
        val p = ParticleSystem()
        p.reset(season, Biome.LOW_VEGETATION, mode, SceneClock.daylight(mode), 540, 1200, hud, 7L)
        repeat(steps) { p.update(0.05f) }
        val out = FloatArray(p.capacity * 24)
        val n = p.fill(out, leaves)
        return out.copyOf(n * 24)
    }

    @Test
    fun eachSeasonHasItsParticles() {
        for (s in Season.values()) assertTrue(quads(s, TimeMode.NIGHT).isNotEmpty(), "$s at night")
        // Fireflies only at dusk and at night (SDD §6.4).
        assertTrue(quads(Season.SUMMER, TimeMode.DAY).isEmpty())
        val p = ParticleSystem()
        p.reset(Season.SUMMER, Biome.LOW_VEGETATION, TimeMode.DAY, 1f, 540, 1200, hud, 1L)
        assertFalse(p.active)
    }

    @Test
    fun deterministic() {
        for (s in Season.values()) assertTrue(quads(s, TimeMode.DUSK, 40).contentEquals(quads(s, TimeMode.DUSK, 40)), "$s")
    }

    @Test
    fun keepsOutOfTheHudAndInsideTheScreen() {
        for (s in Season.values()) for (steps in listOf(0, 100, 600)) {
            val q = quads(s, TimeMode.NIGHT, steps)
            var i = 0
            while (i < q.size) {
                // Particle centre = mean of its four corners.
                var cx = 0f; var cy = 0f
                for (v in 0 until 4) { cx += q[i + v * 6] / 4f; cy += q[i + v * 6 + 1] / 4f }
                assertFalse(cx > hud[0] && cx < hud[2] && cy > hud[1] && cy < hud[3], "$s particle in the HUD at ($cx, $cy)")
                assertTrue(cx > -0.06f * 540 && cx < 1.06f * 540 && cy > 0f && cy < 1.06f * 1200, "$s particle off screen ($cx, $cy)")
                i += 24
            }
        }
    }

    @Test
    fun largeStepsAreCapped() {
        val a = ParticleSystem()
        val b = ParticleSystem()
        a.reset(Season.WINTER, Biome.LOW_VEGETATION, TimeMode.DAY, 1f, 540, 1200, hud, 3L)
        b.reset(Season.WINTER, Biome.LOW_VEGETATION, TimeMode.DAY, 1f, 540, 1200, hud, 3L)
        a.update(5f)
        b.update(0.1f)
        val oa = FloatArray(a.capacity * 24)
        val ob = FloatArray(b.capacity * 24)
        assertEquals(a.fill(oa, leaves), b.fill(ob, leaves))
        assertTrue(oa.contentEquals(ob))
    }
}
