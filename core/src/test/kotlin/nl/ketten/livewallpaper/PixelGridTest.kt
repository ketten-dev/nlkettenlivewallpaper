package nl.ketten.livewallpaper

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PixelGridTest {
    @Test fun autoPixelSizeFromDensity() {
        assertEquals(1, PixelGrid.autoPixelSize(0.6f))   // desktop
        assertEquals(1, PixelGrid.autoPixelSize(1.5f))   // hdpi
        assertEquals(2, PixelGrid.autoPixelSize(2.625f)) // typical phone
        assertEquals(2, PixelGrid.autoPixelSize(3.0f))
        assertEquals(3, PixelGrid.autoPixelSize(3.5f))
        assertEquals(4, PixelGrid.autoPixelSize(8f))     // capped
    }

    @Test fun artSizeRoundsUp() {
        assertEquals(1080, PixelGrid.artSize(1080, 1))
        assertEquals(540, PixelGrid.artSize(1080, 2))
        assertEquals(360, PixelGrid.artSize(1080, 3))
        assertEquals(604, PixelGrid.artSize(1812, 3))
        assertEquals(453, PixelGrid.artSize(1812, 4))   // 1812 / 4 = 453
        assertEquals(726, PixelGrid.artSize(2176, 3))   // 2176 / 3 = 725.3 -> 726
    }

    @Test fun hudBlockBounds() {
        // LOW: centre 0.36h, 0.26h high, 0.70w wide (SDD §5.3)
        // Exact block: x 162..918, y 552..1176. Rounded outward, so at most one pixel larger.
        val b = HudLayout.blockBounds(HudPosition.LOW, 1080, 2400)
        assertTrue(b[0] in 161..162 && b[1] in 551..552 && b[2] in 918..919 && b[3] in 1176..1177, b.joinToString())
    }
}
