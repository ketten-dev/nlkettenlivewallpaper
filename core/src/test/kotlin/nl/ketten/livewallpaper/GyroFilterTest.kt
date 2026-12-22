package nl.ketten.livewallpaper

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GyroFilterTest {
    private fun deg(d: Double) = (d * PI / 180.0).toFloat()

    @Test
    fun tiltGivesHorizonAndSettlesBack() {
        val f = GyroFilter()
        f.update(deg(10.0), deg(30.0), 0f)            // the way it is held becomes neutral
        repeat(10) { f.update(deg(10.0 + 12.5), deg(30.0), 0.05f) }
        assertTrue(f.x > 0.4f && f.x < 0.55f, "half the full tilt: ${f.x}")
        assertEquals(0f, f.y, 0.01f)
        // Held still in the new position: the neutral follows and the scene drifts back to the middle.
        repeat(400) { f.update(deg(22.5), deg(30.0), 0.05f) }
        assertEquals(0f, f.x, 0.02f)
    }

    @Test
    fun clipsAtFullTilt() {
        val f = GyroFilter()
        f.update(0f, 0f, 0f)
        repeat(20) { f.update(deg(-60.0), deg(60.0), 0.05f) }
        assertTrue(f.x >= -1f && f.x < -0.9f, "x ${f.x}")
        assertTrue(f.y <= 1f && f.y > 0.9f, "y ${f.y}")
    }

    @Test
    fun rollWrapsAroundPi() {
        val f = GyroFilter()
        f.update(deg(175.0), 0f, 0f)
        repeat(10) { f.update(deg(-175.0), 0f, 0.05f) }   // +10°, across the seam
        assertTrue(f.x > 0.3f && f.x < 0.45f, "x ${f.x}")
    }

    @Test
    fun stillPhoneAsksNoFrames() {
        val f = GyroFilter()
        f.update(0.1f, 0.2f, 0f)
        var frames = 0
        repeat(200) { if (f.update(0.1f, 0.2f, 0.05f)) frames++ }
        assertEquals(0, frames)
        assertTrue(f.update(0.1f + deg(5.0), 0.2f, 0.05f))
        f.reset()
        assertFalse(f.update(1f, 1f, 0.05f))
        assertEquals(0f, f.x)
    }
}
