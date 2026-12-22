package nl.ketten.livewallpaper

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WallpaperSettingsTest {
    private val live = LocalDateTime.of(2026, 12, 17, 21, 45)

    @Test
    fun req23PreviewActiveAndBackToLive() {
        assertFalse(WallpaperSettings().previewActive)
        assertTrue(WallpaperSettings(previewTime = 0).previewActive)
        assertTrue(WallpaperSettings(previewDate = 100).previewActive)
        val p = WallpaperSettings(previewTime = 600, previewDate = 100, contactText = "x", nightDim = 0.3f)
        val l = p.live()
        assertFalse(l.previewActive)
        assertNull(l.previewTime)
        assertNull(l.previewDate)
        // Only the preview values go; the rest stays.
        assertEquals(p.copy(previewTime = null, previewDate = null), l)
    }

    @Test
    fun previewOverridesTheMoment() {
        assertEquals(live, WallpaperSettings().effectiveNow(live))
        assertEquals(LocalDateTime.of(2026, 12, 17, 6, 30), WallpaperSettings(previewTime = 390).effectiveNow(live))
        assertEquals(LocalDateTime.of(2026, 4, 10, 21, 45), WallpaperSettings(previewDate = 100).effectiveNow(live))
        // Day 366 in a year of 365 days is 31 December.
        assertEquals(LocalDate.of(2026, 12, 31), WallpaperSettings(previewDate = 366).effectiveNow(live).toLocalDate())
    }

    @Test
    fun seasonFollowsModeOrDate() {
        val s = WallpaperSettings(previewDate = 100)
        assertEquals(Season.SPRING, s.season(s.effectiveNow(live).toLocalDate()))
        assertEquals(Season.AUTUMN, s.copy(seasonMode = Season.AUTUMN).season(live.toLocalDate()))
    }

    @Test
    fun sanitizedKeepsValuesInRange() {
        val s = WallpaperSettings(
            contactText = "  " + "A".repeat(50) + " ", pixelSize = 9, maxFps = 60, nightDim = 2f, previewTime = 1440, previewDate = 0
        ).sanitized()
        assertEquals(WallpaperSettings.CONTACT_MAX, s.contactText.length)
        assertEquals(4, s.pixelSize)
        assertEquals(20, s.maxFps)
        assertEquals(0.7f, s.nightDim)
        assertFalse(s.previewActive)
        assertEquals(WallpaperSettings(), WallpaperSettings().sanitized())
    }

    @Test
    fun req33WebsiteUrl() {
        assertEquals("https://www.ketten.nl/?utm_source=wallpaper&utm_medium=android", WEBSITE_URL)
    }
}
