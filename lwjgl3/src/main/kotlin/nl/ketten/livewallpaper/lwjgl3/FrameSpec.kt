package nl.ketten.livewallpaper.lwjgl3

import com.badlogic.gdx.utils.JsonReader
import nl.ketten.livewallpaper.HudPosition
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
) {
    companion object {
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
            return frames
        }

        /**
         * Reads `{"frames": [ {"name": "...", "width": 1080, "height": 2400, "pixelSize": 2,
         * "hud": "LOW", "time": "2026-12-17T21:45", "battery": 73, "pattern": false} ]}`.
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
                )
                child = child.next
                i++
            }
            return out
        }
    }
}
