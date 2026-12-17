package nl.ketten.livewallpaper

import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class SceneClockTest {
    private fun s(m: Int, d: Int, y: Int = 2026) = SceneClock.season(LocalDate.of(y, m, d))

    @Test
    fun req08SeasonBoundaries() {
        assertEquals(Season.WINTER, s(2, 28))
        assertEquals(Season.SPRING, s(3, 1))
        assertEquals(Season.SPRING, s(5, 31))
        assertEquals(Season.SUMMER, s(6, 1))
        assertEquals(Season.SUMMER, s(8, 31))
        assertEquals(Season.AUTUMN, s(9, 1))
        assertEquals(Season.AUTUMN, s(11, 30))
        assertEquals(Season.WINTER, s(12, 1))
        assertEquals(Season.WINTER, s(2, 29, 2028))
        assertEquals(Season.WINTER, s(1, 1))
    }

    @Test
    fun req09TimeModeAtEveryBoundaryMinute() {
        fun m(h: Int, min: Int) = SceneClock.timeMode(LocalTime.of(h, min))
        assertEquals(TimeMode.NIGHT, m(5, 59))
        assertEquals(TimeMode.DUSK, m(6, 0))
        assertEquals(TimeMode.DUSK, m(8, 59))
        assertEquals(TimeMode.DAY, m(9, 0))
        assertEquals(TimeMode.DAY, m(18, 59))
        assertEquals(TimeMode.DUSK, m(19, 0))
        assertEquals(TimeMode.DUSK, m(21, 59))
        assertEquals(TimeMode.NIGHT, m(22, 0))
        assertEquals(TimeMode.NIGHT, m(0, 0))
        assertEquals(TimeMode.NIGHT, m(23, 59))
        // Every minute of the day belongs to exactly the mode of its hour.
        for (t in 0 until 1440) {
            val h = t / 60
            val expected = if (h in 9..18) TimeMode.DAY else if (h in 6..8 || h in 19..21) TimeMode.DUSK else TimeMode.NIGHT
            assertEquals(expected, m(h, t % 60))
        }
    }

    @Test
    fun daylightFactors() {
        assertEquals(1f, SceneClock.daylight(TimeMode.DAY))
        assertEquals(0.78f, SceneClock.daylight(TimeMode.DUSK))
        assertEquals(0.55f, SceneClock.daylight(TimeMode.NIGHT), 1e-6f)
        assertEquals(0.3f, SceneClock.daylight(TimeMode.NIGHT, 0.9f), 1e-6f)
    }
}
