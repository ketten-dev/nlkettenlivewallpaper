package nl.ketten.livewallpaper.lwjgl3

import com.badlogic.gdx.utils.JsonReader
import nl.ketten.livewallpaper.HudPosition
import nl.ketten.livewallpaper.Biome
import nl.ketten.livewallpaper.PlantStyle
import nl.ketten.livewallpaper.Season
import java.io.File
import java.time.LocalDateTime

/**
 * One frame for `--export` and `renderTests` (SDD §11). Fields for biome, season, weather and
 * horizon are added in the phases that introduce them.
 */
data class FrameSpec(
    val name: String,
    val width: Int,
    val height: Int,
    /** null = AUTO (desktop density). */
    val pixelSize: Int?,
    val hud: HudPosition = HudPosition.LOW,
    val time: LocalDateTime = LocalDateTime.of(2026, 12, 17, 21, 45),
    val battery: Int = 73,
    /** Draw the test figure (solid bars k/5 and a ramp). */
    val pattern: Boolean = false,
    /** Launcher swipe 0..1. */
    val swipe: Float = 0.5f,
    /** Gyro horizon −1..1. */
    val horizonX: Float = 0f,
    val horizonY: Float = 0f,
    /** Render tests: name of the neutral frame this one is compared with (REQ-11, REQ-12). */
    val motionOf: String? = null,
    /** The two LEDs on the PCB. */
    val leds: Boolean = true,
    /** Lamps tapped out, added up: 1 = left, 2 = right, 4 = the avenue. */
    val ledsOut: Int = 0,
    /** The light of left, right and avenue on its way, 0..1; null = settled. */
    val climb: List<Float>? = null,
    /** Growth g; null = from [time] (SDD §6.1). */
    val growth: Float? = null,
    /** Leave the HUD out and check that the free zone is black (REQ-06). */
    val hudHidden: Boolean = false,
    /** The setting `hud_enabled`: off = no HUD and no shadow of it either. */
    val hudEnabled: Boolean = true,
    /** Tap ring: x, y (fractions, 0 = bottom) and age in seconds; null = none. */
    val tap: List<Float>? = null,
    val charging: Boolean = false,
    val plantStyle: PlantStyle = PlantStyle.FLOWING,
    /** Render tests: name of a frame this one must equal pixel for pixel (REQ-07). */
    val sameAs: String? = null,
    /** Render tests: frames of one group must show more vegetation in this order (REQ-05). */
    val coverageGroup: String? = null,
    /** null = from the date (SDD §6.4). */
    val season: Season? = null,
    /** Landscape; default LOW_VEGETATION. */
    val biome: Biome = Biome.LOW_VEGETATION,
    /** Wind on, and the animation time of the frame in seconds (SDD §6.3). */
    val wind: Boolean = true,
    val windTime: Float = 0f,
    /** Season particles. */
    val particles: Boolean = true,
    /** Render tests: name of a frame with another wind time whose PCB area must be identical (REQ-13). */
    val windOf: String? = null,
    /** Settings of phase 6: contact line, lock screen, PREVIEW label (preview time = the frame's time). */
    val contact: String = "",
    val locked: Boolean = false,
    val hudOnLockscreen: Boolean = false,
    val preview: Boolean = false,
    /** Render tests: name of a frame whose logo and subtitle must be identical (REQ-24: layout does not jump). */
    val hudTopOf: String? = null,
) {
    companion object {
        /** Corners of the motion range: horizonX, horizonY, swipe. */
        private val EXTREMES = listOf(floatArrayOf(1f, 1f, 1f), floatArrayOf(-1f, -1f, 0f), floatArrayOf(1f, -1f, 1f), floatArrayOf(-1f, 1f, 0f))

        /** Formats of the render-test matrix (SDD §10). */
        val FORMATS = listOf(1080 to 2400, 1080 to 1920, 1812 to 2176, 1600 to 2560)

        /** Phase 2 matrix: every format × pixelSize 1..4 × HUD position, plus the test figure per format and pixelSize. */
        fun renderTestMatrix(): List<FrameSpec> {
            val frames = ArrayList<FrameSpec>()
            for ((w, h) in FORMATS) for (p in 1..4) {
                for (hud in HudPosition.values()) {
                    frames += FrameSpec("hud-${hud.name.lowercase()}-${w}x$h-p$p", w, h, p, hud)
                }
                frames += FrameSpec("pattern-${w}x$h-p$p", w, h, p, pattern = true)
            }
            // REQ-12: swipe and tilt move the PCB; the HUD stays put (REQ-11: HUD displacement = 0).
            for ((w, h) in FORMATS) {
                val neutral = "motion-neutral-${w}x$h"
                frames += FrameSpec(neutral, w, h, 2)
                frames += FrameSpec("motion-swipe0-${w}x$h", w, h, 2, swipe = 0f, motionOf = neutral)
                frames += FrameSpec("motion-swipe1-${w}x$h", w, h, 2, swipe = 1f, motionOf = neutral)
                frames += FrameSpec("motion-tiltleft-${w}x$h", w, h, 2, horizonX = -1f, motionOf = neutral)
                frames += FrameSpec("motion-tiltright-${w}x$h", w, h, 2, horizonX = 1f, motionOf = neutral)
                frames += FrameSpec("motion-tiltdown-${w}x$h", w, h, 2, horizonY = -1f, motionOf = neutral)
                frames += FrameSpec("motion-tiltup-${w}x$h", w, h, 2, horizonY = 1f, motionOf = neutral)
                frames += FrameSpec("ledsoff-${w}x$h", w, h, 2, leds = false, motionOf = neutral)
                // REQ-07: the same input gives the same picture.
                frames += FrameSpec("repeat-${w}x$h", w, h, 2, sameAs = neutral)
                // REQ-13: board and plant feet stand still in the wind.
                val calm = "wind-a-${w}x$h"
                frames += FrameSpec(calm, w, h, 2, particles = false, windTime = 0f)
                frames += FrameSpec("wind-b-${w}x$h", w, h, 2, particles = false, windTime = 1.7f, windOf = calm)
                // REQ-23 and REQ-24: PREVIEW label and contact line; on the lock screen the clock goes, the rest stays.
                val open = "hud-open-${w}x$h"
                frames += FrameSpec(open, w, h, 2, particles = false, wind = false, contact = "info@ketten.nl", preview = true)
                frames += FrameSpec("hud-locked-${w}x$h", w, h, 2, particles = false, wind = false, contact = "info@ketten.nl", preview = true, locked = true, hudTopOf = open)
                // REQ-05 and REQ-02: vegetation grows with g; at g = 0 only the base, black above it.
                for (g in listOf(0f, 0.5f, 1f)) {
                    // Without particles: since the scene runs to the top edge they may drift above the plants.
                    frames += FrameSpec("growth-g${(g * 100).toInt()}-${w}x$h", w, h, 2, growth = g, hudHidden = true, coverageGroup = "growth-${w}x$h", particles = false)
                }
            }
            // REQ-06: at g = 1 without HUD the free zone stays black, for every HUD position, pixel size and at the
            // extremes of tilt and swipe.
            for ((w, h) in FORMATS) for (hud in HudPosition.values()) {
                for (p in listOf(1, 2, 4)) frames += FrameSpec("zone-${hud.name.lowercase()}-${w}x$h-p$p", w, h, p, hud, growth = 1f, hudHidden = true)
                for ((i, m) in EXTREMES.withIndex()) {
                    frames += FrameSpec("zone-${hud.name.lowercase()}-${w}x$h-x$i", w, h, 2, hud, growth = 1f, hudHidden = true,
                        horizonX = m[0], horizonY = m[1], swipe = m[2])
                }
            }
            // Phase 7: the other biomes on every format: neutral (REQ-01, -25), tilted (REQ-11), growing (REQ-02, -05),
            // the HUD shadow (REQ-06), and every season once (bare deciduous winter, snow on the pines).
            for (b in Biome.values()) {
                if (b == Biome.LOW_VEGETATION) continue
                val tag = b.name.lowercase()
                for ((w, h) in FORMATS) {
                    val neutral = "biome-$tag-${w}x$h"
                    frames += FrameSpec(neutral, w, h, 2, biome = b)
                    frames += FrameSpec("biome-$tag-tilt-${w}x$h", w, h, 2, biome = b, horizonX = 1f, swipe = 1f, motionOf = neutral)
                    for (g in listOf(0f, 0.5f, 1f)) {
                        frames += FrameSpec("biome-$tag-g${(g * 100).toInt()}-${w}x$h", w, h, 2, biome = b, growth = g, hudHidden = true, coverageGroup = "biome-$tag-${w}x$h", particles = false)
                    }
                    frames += FrameSpec("biome-$tag-zone-${w}x$h", w, h, 2, HudPosition.HIGH, biome = b, growth = 1f, hudHidden = true)
                }
                for (season in Season.values()) frames += FrameSpec("biome-$tag-${season.name.lowercase()}", 1080, 2400, 2, biome = b, season = season)
            }
            return frames
        }

        /**
         * Reads `{"frames": [ {"name": "...", "width": 1080, "height": 2400, "pixelSize": 2,
         * "hud": "LOW", "time": "2026-12-17T21:45", "battery": 73, "pattern": false,
         * "swipe": 0.5, "horizonX": 0, "horizonY": 0, "leds": true, "growth": 0.5, "hudHidden": false} ]}`.
         * Without "growth" the growth follows "time".
         */
        fun readSpecFile(file: File): List<FrameSpec> {
            val root = JsonReader().parse(file.readText())
            val frames = root.get("frames") ?: throw IllegalArgumentException("$file: no \"frames\" array")
            val out = ArrayList<FrameSpec>()
            var child = frames.child
            var i = 0
            while (child != null) {
                out += FrameSpec(
                    name = child.getString("name", "frame-$i"),
                    width = child.getInt("width", 1080),
                    height = child.getInt("height", 2400),
                    pixelSize = if (child.has("pixelSize")) child.getInt("pixelSize") else null,
                    hud = HudPosition.valueOf(child.getString("hud", "LOW").uppercase()),
                    time = if (child.has("time")) LocalDateTime.parse(child.getString("time")) else LocalDateTime.of(2026, 12, 17, 21, 45),
                    battery = child.getInt("battery", 73),
                    pattern = child.getBoolean("pattern", false),
                    swipe = child.getFloat("swipe", 0.5f),
                    horizonX = child.getFloat("horizonX", 0f),
                    horizonY = child.getFloat("horizonY", 0f),
                    leds = child.getBoolean("leds", true),
                    ledsOut = child.getInt("ledsOut", 0),
                    climb = child.get("climb")?.asFloatArray()?.toList(),
                    growth = if (child.has("growth")) child.getFloat("growth") else null,
                    hudEnabled = child.getBoolean("hudEnabled", true),
                    tap = child.get("tap")?.asFloatArray()?.toList(),
                    charging = child.getBoolean("charging", false),
                    plantStyle = PlantStyle.valueOf(child.getString("plantStyle", "FLOWING").uppercase()),
                    hudHidden = child.getBoolean("hudHidden", false),
                    season = if (child.has("season")) Season.valueOf(child.getString("season").uppercase()) else null,
                    biome = if (child.has("biome")) Biome.valueOf(child.getString("biome").uppercase()) else Biome.LOW_VEGETATION,
                    wind = child.getBoolean("wind", true),
                    windTime = child.getFloat("windTime", 0f),
                    particles = child.getBoolean("particles", true),
                    contact = child.getString("contact", ""),
                    locked = child.getBoolean("locked", false),
                    hudOnLockscreen = child.getBoolean("hudOnLockscreen", false),
                    preview = child.getBoolean("preview", false),
                )
                child = child.next
                i++
            }
            return out
        }
    }
}
