package nl.ketten.livewallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperConfigTest {

    @Test
    fun plantStyleCyclesAndParsesPrefs() {
        assertEquals(PlantStyle.VINES, PlantStyle.fromPref(null))
        assertEquals(PlantStyle.VINES, PlantStyle.fromPref("unknown"))
        assertEquals(PlantStyle.BANANA, PlantStyle.fromPref("banana"))
        assertEquals(PlantStyle.BAMBOO, PlantStyle.fromPref("bamboo"))
        assertEquals(PlantStyle.FERN, PlantStyle.fromPref("fern"))
        assertEquals(PlantStyle.FUNGI, PlantStyle.fromPref("fungi"))
        assertEquals(PlantStyle.BANANA, PlantStyle.VINES.next())
        assertEquals(PlantStyle.BAMBOO, PlantStyle.BANANA.next())
        assertEquals(PlantStyle.FERN, PlantStyle.BAMBOO.next())
        assertEquals(PlantStyle.FUNGI, PlantStyle.FERN.next())
        assertEquals(PlantStyle.VINES, PlantStyle.FUNGI.next())
    }

    @Test
    fun componentDefaultsAndBoundsAreValid() {
        val cfg = WallpaperConfig()
        assertEquals(PlantStyle.VINES, cfg.plantStyle)
        assertEquals(WallpaperPrefs.DEFAULT_COMPONENTS, cfg.componentCount)
        assertTrue(cfg.componentCount in WallpaperPrefs.MIN_COMPONENTS..WallpaperPrefs.MAX_COMPONENTS)
        assertEquals(0, WallpaperPrefs.MIN_COMPONENTS)
        assertEquals(24, WallpaperPrefs.MAX_COMPONENTS)
    }

    @Test
    fun growthFactorRemainsSmoothAcrossDayCycle() {
        val morning = SpectralRecipe.computeGrowthFactor(7.0f)
        val midday = SpectralRecipe.computeGrowthFactor(13.5f)
        val evening = SpectralRecipe.computeGrowthFactor(20.5f)
        val lateNight = SpectralRecipe.computeGrowthFactor(23.9f)
        val afterMidnight = SpectralRecipe.computeGrowthFactor(0.1f)

        assertTrue(morning < midday)
        assertTrue(midday < evening)
        assertTrue(kotlin.math.abs(lateNight - afterMidnight) < 0.05f)
    }

    @Test
    fun localizationResourceIdsAreDistinct() {
        val plantResIds = PlantStyle.entries.map { it.labelRes }.toSet()
        assertEquals(PlantStyle.entries.size, plantResIds.size)

        val spectrumResIds = SpectrumMode.entries.map { it.labelRes }.toSet()
        assertEquals(SpectrumMode.entries.size, spectrumResIds.size)

        val phaseResIds = setOf(
            SpectralRecipe.growthPhaseLabelRes(7.0f),
            SpectralRecipe.growthPhaseLabelRes(13.0f),
            SpectralRecipe.growthPhaseLabelRes(20.0f),
            SpectralRecipe.growthPhaseLabelRes(2.0f),
        )
        assertEquals(4, phaseResIds.size)
    }
}
