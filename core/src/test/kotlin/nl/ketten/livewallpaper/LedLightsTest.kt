package nl.ketten.livewallpaper

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedLightsTest {
    private val points = floatArrayOf(300f, 150f, 780f, 150f)
    private fun hit(x: Float, y: Float) = LedLights.hit(x, y, points, 1080, 2400)

    @Test
    fun tapMeansTheLedBelowIt() {
        assertEquals(0, hit(300f, 150f))
        assertEquals(1, hit(790f, 400f)) // above the dock
        assertEquals(-1, hit(540f, 150f)) // between them
        assertEquals(-1, hit(540f, 1200f)) // the middle of the screen
        assertEquals(-1, hit(100f, 1800f)) // the plants themselves
        assertEquals(-1, hit(100f, 150f)) // beside the lamp
    }

    @Test
    fun theAvenueLightsUpFromNearToFar() {
        assertEquals(LedLights.AVENUE, hit(540f, 800f))
        val l = LedLights()
        l.out = 4
        l.snap()
        for (row in -1..3) assertEquals(0f, l.avenue(row))
        l.out = 0
        l.step(0.75f)
        assertEquals(1f, l.avenue(3))
        assertEquals(0f, l.avenue(-1))
        l.step(1f)
        for (row in -1..3) assertEquals(1f, l.avenue(row))
        assertFalse(l.fading)
    }

    @Test
    fun oneLampFadesAndTheOtherStays() {
        val l = LedLights()
        assertFalse(l.fading)
        l.out = 1
        repeat(5) { l.step(0.1f) }
        assertTrue(l.fading && l.climb[0] in 0.1f..0.9f)
        assertEquals(1f, l.level[0]) // the lamp itself goes out last
        repeat(10) { l.step(0.1f) }
        assertFalse(l.fading)
        assertEquals(0f, l.level[0])
        assertEquals(1f, l.climb[1])
    }
}
