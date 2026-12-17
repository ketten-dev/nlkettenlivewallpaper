package nl.ketten.livewallpaper

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** The website, only in the settings screen; the wallpaper itself never shows a URL or opens a link (SDD §3.5). */
const val WEBSITE_URL = "https://www.ketten.nl/?utm_source=wallpaper&utm_medium=android"

/**
 * The user's settings (SDD §3.3) as the wallpaper uses them. The platform reads and writes them
 * (Android: SharedPreferences `ketten_wallpaper_prefs`); core only resolves them.
 * Weather follows in phase 9.
 */
data class WallpaperSettings(
    val windEnabled: Boolean = true,
    val particlesEnabled: Boolean = true,
    val ledsEnabled: Boolean = true,
    val amberHangers: AmberHangers = AmberHangers.FEW,
    /** Landscape (SDD §6.2). */
    val biome: Biome = Biome.LOW_VEGETATION,
    val hudPosition: HudPosition = HudPosition.LOW,
    /** Gyro perspective (SDD §3.1, REQ-14): opt-in, the sensor runs only while on and visible. */
    val gyroEnabled: Boolean = false,
    val hudOnLockscreen: Boolean = false,
    /** Optional line under the battery; empty = none. */
    val contactText: String = "",
    /** null = AUTO from the screen density. */
    val pixelSize: Int? = null,
    val maxFps: Int = 20,
    val nightDim: Float = SceneClock.NIGHT_DIM_DEFAULT,
    /** null = AUTO, the season from the (live or preview) date. */
    val seasonMode: Season? = null,
    /** Preview overrides: minutes after midnight and day of the year; null = live. */
    val previewTime: Int? = null,
    val previewDate: Int? = null,
) {
    /** One preview value set: the HUD shows `PREVIEW` and settings offer "Back to live" (REQ-23). */
    val previewActive get() = previewTime != null || previewDate != null

    /** The same settings with every preview value cleared ("Back to live"). */
    fun live() = copy(previewTime = null, previewDate = null)

    /** Values in their allowed ranges; what the platform reads passes through here. */
    fun sanitized() = copy(
        contactText = contactText.trim().take(CONTACT_MAX),
        pixelSize = pixelSize?.coerceIn(1, 4),
        maxFps = if (maxFps in FPS_CHOICES) maxFps else 20,
        nightDim = if (nightDim.isNaN()) SceneClock.NIGHT_DIM_DEFAULT else nightDim.coerceIn(0f, 0.7f),
        previewTime = previewTime?.takeIf { it in 0 until 1440 },
        previewDate = previewDate?.takeIf { it in 1..366 },
    )

    /**
     * The moment the wallpaper shows (SDD §3.3, priority rules): the preview date sets the date text, the season
     * (at AUTO), the growth day; the preview time sets the clock and the growth. A day 366 in a short year is 365.
     */
    fun effectiveNow(live: LocalDateTime): LocalDateTime {
        val date = previewDate?.let { LocalDate.ofYearDay(live.year, it.coerceAtMost(live.toLocalDate().lengthOfYear())) } ?: live.toLocalDate()
        val time = previewTime?.let { LocalTime.of(it / 60, it % 60) } ?: live.toLocalTime()
        return LocalDateTime.of(date, time)
    }

    /** The season shown on [date]: fixed by [seasonMode], or from the date. */
    fun season(date: LocalDate): Season = seasonMode ?: SceneClock.season(date)

    companion object {
        const val CONTACT_MAX = 32
        val FPS_CHOICES = intArrayOf(15, 20, 30)
    }
}
