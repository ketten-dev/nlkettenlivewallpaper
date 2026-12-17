package nl.ketten.livewallpaper

/** Position of the HUD block; [center] is the block's middle as a fraction of the screen height (SDD §5.3). */
enum class HudPosition(val center: Float) { LOW(0.36f), MIDDLE(0.57f), HIGH(0.72f) }

/**
 * The palette (SDD §4.1), after the original KETTEN artwork: a neon green ramp 0..5 on black and an amber accent
 * ramp 6..8. Every pixel on screen is exactly one of these (REQ-01).
 */
object Palette {
    /** RGBA8888: index 0..5 green (black, deep, dark, mid, neon, mint), 6..8 amber (dark, amber, light). */
    val RGBA = intArrayOf(
        0x000000FF, 0x062B16FF, 0x0D5A2CFF, 0x179447FF, 0x2EE06EFF, 0xB4FFD0FF.toInt(),
        0x5C3A00FF, 0xD68A00FF.toInt(), 0xFFC94AFF.toInt(),
    )

    /** Number of green tints. */
    const val GREENS = 6

    /** Intensity that gives palette index [k] solid, without dither (SDD §4.2). Exact in an 8-bit FBO (51·k). */
    fun tint(k: Int): Float = k * 0.2f
}

/** Biomes (SDD §3.2, §6.2). Phase 4 builds LOW_VEGETATION; the others follow in phase 7. */
/** How many hanging amber charms the vines carry (setting `amber_hangers`): the chance per eligible twig. */
enum class AmberHangers(val chance: Float) { OFF(0f), FEW(0.05f), MANY(0.18f) }

enum class Biome { JUNGLE, DECIDUOUS_FOREST, PINE_FOREST, LOW_VEGETATION, MICRO_BIOLOGY }

enum class Season { SPRING, SUMMER, AUTUMN, WINTER }
