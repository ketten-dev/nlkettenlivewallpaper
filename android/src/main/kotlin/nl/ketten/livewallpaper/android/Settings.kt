package nl.ketten.livewallpaper.android

import android.content.Context
import android.content.SharedPreferences
import nl.ketten.livewallpaper.Season
import nl.ketten.livewallpaper.WallpaperSettings

/**
 * The wallpaper's settings in SharedPreferences `ketten_wallpaper_prefs` (SDD §3.3). Enums are stored by name,
 * AUTO and "live" as a missing key. Biome and weather keys follow in phases 7 and 9.
 */
object Settings {
    const val FILE = "ketten_wallpaper_prefs"
    const val WIND = "wind_enabled"
    const val PARTICLES = "particles_enabled"
    /** Until 2.0.0 one switch for all LEDs; who had it off starts with all lamps out. */
    private const val LEDS_OLD = "leds_enabled"
    const val LEDS_OUT = "leds_out"
    const val TOUCH_RING = "touch_ring"
    const val TOUCH_LEDS = "touch_leds"
    const val AMBER = "amber_hangers"
    const val BIOME = "biome"
    const val PLANT_STYLE = "plant_style"
    const val HUD_ENABLED = "hud_enabled"
    const val HUD_POSITION = "hud_position"
    const val HUD_ON_LOCKSCREEN = "hud_on_lockscreen"
    const val GYRO = "gyro_enabled"
    const val CONTACT = "contact_text"
    const val PIXEL_SIZE = "pixel_size"
    const val MAX_FPS = "max_fps"
    const val NIGHT_DIM = "night_dim"
    const val SEASON = "season_mode"
    const val PREVIEW_TIME = "preview_time"
    const val PREVIEW_DATE = "preview_date"

    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun read(c: Context): WallpaperSettings {
        val p = prefs(c)
        val d = WallpaperSettings()
        return WallpaperSettings(
            windEnabled = p.getBoolean(WIND, d.windEnabled),
            particlesEnabled = p.getBoolean(PARTICLES, d.particlesEnabled),
            ledsOut = p.getInt(LEDS_OUT, if (p.getBoolean(LEDS_OLD, true)) d.ledsOut else 7),
            touchRing = p.getBoolean(TOUCH_RING, d.touchRing),
            touchLeds = p.getBoolean(TOUCH_LEDS, d.touchLeds),
            amberHangers = enumOr(p.getString(AMBER, null), d.amberHangers),
            biome = enumOr(p.getString(BIOME, null), d.biome),
            plantStyle = enumOr(p.getString(PLANT_STYLE, null), d.plantStyle),
            hudEnabled = p.getBoolean(HUD_ENABLED, d.hudEnabled),
            hudPosition = enumOr(p.getString(HUD_POSITION, null), d.hudPosition),
            hudOnLockscreen = p.getBoolean(HUD_ON_LOCKSCREEN, d.hudOnLockscreen),
            gyroEnabled = p.getBoolean(GYRO, d.gyroEnabled),
            contactText = p.getString(CONTACT, null) ?: d.contactText,
            pixelSize = p.getInt(PIXEL_SIZE, 0).takeIf { it in 1..4 },
            maxFps = p.getInt(MAX_FPS, d.maxFps),
            nightDim = p.getFloat(NIGHT_DIM, d.nightDim),
            seasonMode = p.getString(SEASON, null)?.let { runCatching { Season.valueOf(it) }.getOrNull() },
            previewTime = if (p.contains(PREVIEW_TIME)) p.getInt(PREVIEW_TIME, 0) else null,
            previewDate = if (p.contains(PREVIEW_DATE)) p.getInt(PREVIEW_DATE, 1) else null,
        ).sanitized()
    }

    fun edit(c: Context, block: SharedPreferences.Editor.() -> Unit) {
        prefs(c).edit().apply(block).apply()
    }

    /** "Back to live" (REQ-23): clears every preview value and nothing else. */
    fun backToLive(c: Context) = edit(c) {
        remove(PREVIEW_TIME)
        remove(PREVIEW_DATE)
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default
}
