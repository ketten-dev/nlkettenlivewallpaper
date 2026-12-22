package nl.ketten.livewallpaper

import java.time.LocalDate
import java.time.LocalTime

/** Time of day for the light (SDD §6.6). */
enum class TimeMode { DAY, DUSK, NIGHT }

/**
 * Season and time of day (SDD §6.4, §6.6). Pure functions of the date and the clock.
 *
 *   Season (meteorological): Mar–May spring, Jun–Aug summer, Sep–Nov autumn, Dec–Feb winter (29 Feb is winter).
 *   DAY 09:00–18:59 (light 1.00), DUSK 06:00–08:59 and 19:00–21:59 (0.78), NIGHT 22:00–05:59 (1 − night_dim).
 */
object SceneClock {
    /** Default of the setting `night_dim` (SDD §3.3). */
    const val NIGHT_DIM_DEFAULT = 0.45f

    fun season(date: LocalDate): Season = when (date.monthValue) {
        3, 4, 5 -> Season.SPRING
        6, 7, 8 -> Season.SUMMER
        9, 10, 11 -> Season.AUTUMN
        else -> Season.WINTER
    }

    fun timeMode(time: LocalTime): TimeMode = when (time.hour) {
        in 9..18 -> TimeMode.DAY
        in 6..8, in 19..21 -> TimeMode.DUSK
        else -> TimeMode.NIGHT
    }

    /** The light of the scene in [mode]; [nightDim] 0 … 0.7. */
    fun daylight(mode: TimeMode, nightDim: Float = NIGHT_DIM_DEFAULT): Float = when (mode) {
        TimeMode.DAY -> 1f
        TimeMode.DUSK -> 0.78f
        TimeMode.NIGHT -> 1f - nightDim.coerceIn(0f, 0.7f)
    }

    /** How bright the vegetation is in [season] (SDD §6.4): spring a little lighter, autumn and winter lower. */
    fun seasonLight(season: Season): Float = when (season) {
        Season.SPRING -> 1.06f
        Season.SUMMER -> 1f
        Season.AUTUMN -> 0.88f
        Season.WINTER -> 0.92f
    }
}
