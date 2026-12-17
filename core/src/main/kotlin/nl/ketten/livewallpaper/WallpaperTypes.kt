package nl.ketten.livewallpaper

/** Position of the HUD block; [center] is the block's middle as a fraction of the screen height (SDD §5.3). */
enum class HudPosition(val center: Float) { LOW(0.36f), MIDDLE(0.57f), HIGH(0.72f) }

/** The six palette colours (SDD §4.1). Every pixel on screen is exactly one of these (REQ-01). */
object Palette {
    /** RGBA8888, index 0..5. */
    val RGBA = intArrayOf(0x000000FF, 0x143326FF, 0x2B5843FF, 0x589376FF, 0xA7CFAFFF.toInt(), 0xE6F4E9FF.toInt())

    /** Intensity that gives palette index [k] solid, without dither (SDD §4.2). Exact in an 8-bit FBO (51·k). */
    fun tint(k: Int): Float = k * 0.2f
}

/** Biomes (SDD §3.2, §6.2). Phase 4 builds LOW_VEGETATION; the others follow in phase 7. */
enum class Biome { JUNGLE, DECIDUOUS_FOREST, PINE_FOREST, LOW_VEGETATION, MICRO_BIOLOGY }

enum class Season { SPRING, SUMMER, AUTUMN, WINTER }
