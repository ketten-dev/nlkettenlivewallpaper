package nl.ketten.livewallpaper.lwjgl3

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.graphics.PixmapIO
import nl.ketten.livewallpaper.HudPosition
import nl.ketten.livewallpaper.KettenWallpaperApp
import nl.ketten.livewallpaper.Biome
import nl.ketten.livewallpaper.Season
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.Deflater

/** Keys of the desktop preview (SDD §11). The others arrive with the phases that need them. */
class DesktopControls(private val app: KettenWallpaperApp) : InputAdapter() {
    override fun keyDown(keycode: Int): Boolean {
        when (keycode) {
            Input.Keys.P -> {
                app.pixelSizeOverride = app.pixelSize() % 4 + 1
                log("pixelSize ${app.pixelSizeOverride}")
            }
            Input.Keys.H -> {
                app.hudPosition = HudPosition.values()[(app.hudPosition.ordinal + 1) % HudPosition.values().size]
                log("HUD ${app.hudPosition}")
            }
            Input.Keys.R -> {
                app.testPattern = !app.testPattern
                log("test figure ${if (app.testPattern) "on" else "off"}")
            }
            Input.Keys.G -> {
                val g = app.growthOverride ?: app.growth
                app.growthOverride = (g + if (shift()) -0.05f else 0.05f).coerceIn(0f, 1f)
                log("growth g = ${"%.2f".format(app.growthOverride)}")
            }
            Input.Keys.T -> {
                app.fixedTime = (app.fixedTime ?: LocalDateTime.now()).plusMinutes(if (shift()) -15 else 15)
                app.growthOverride = null
                log("time ${app.fixedTime}")
            }
            Input.Keys.D -> {
                app.fixedTime = (app.fixedTime ?: LocalDateTime.now()).plusDays(if (shift()) -1 else 1)
                log("date ${app.fixedTime}")
            }
            Input.Keys.S -> {
                // AUTO → spring → summer → autumn → winter → AUTO
                val all = Season.values()
                app.seasonOverride = app.seasonOverride?.let { if (it.ordinal + 1 < all.size) all[it.ordinal + 1] else null } ?: all[0]
                log("season ${app.seasonOverride ?: "AUTO"}")
            }
            Input.Keys.B -> {
                val all = Biome.values()
                app.biome = all[(app.biome.ordinal + 1) % all.size]
                log("biome ${app.biome}")
            }
            Input.Keys.I -> {
                app.windEnabled = !app.windEnabled
                log("wind ${if (app.windEnabled) "on" else "off"}")
            }
            Input.Keys.L -> {
                app.locked = !app.locked
                log("lock screen ${if (app.locked) "on" else "off"}")
            }
            Input.Keys.E -> {
                app.ledsOn = !app.ledsOn
                log("LEDs ${if (app.ledsOn) "on" else "off"}")
            }
            Input.Keys.NUM_1 -> window(432, 960, "20:9")
            Input.Keys.NUM_2 -> window(450, 800, "16:9")
            Input.Keys.NUM_3 -> window(604, 725, "foldable")
            Input.Keys.NUM_4 -> window(500, 800, "tablet")
            Input.Keys.F -> screenshot()
            Input.Keys.LEFT_BRACKET -> swipe(-0.25f)
            Input.Keys.RIGHT_BRACKET -> swipe(0.25f)
            Input.Keys.LEFT -> tilt(-0.25f, 0f)
            Input.Keys.RIGHT -> tilt(0.25f, 0f)
            Input.Keys.DOWN -> tilt(0f, -0.25f)
            Input.Keys.UP -> tilt(0f, 0.25f)
            else -> return false
        }
        app.overridesChanged()
        return true
    }

    private fun shift() = Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT) || Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT)

    /** Launcher swipe in steps of a quarter: five home screens. */
    private fun swipe(step: Float) {
        app.homeOffsetChanged((app.homeOffsetX + step).coerceIn(0f, 1f))
        log("swipe ${app.homeOffsetX}")
    }

    /** Simulated gyro horizon (SDD §11). */
    private fun tilt(dx: Float, dy: Float) {
        app.horizonX = (app.horizonX + dx).coerceIn(-1f, 1f)
        app.horizonY = (app.horizonY + dy).coerceIn(-1f, 1f)
        log("horizon ${app.horizonX}, ${app.horizonY}")
    }

    private fun window(w: Int, h: Int, label: String) {
        Gdx.graphics.setWindowedMode(w, h)
        log("window $label ${w}x$h")
    }

    private fun screenshot() {
        val w = Gdx.graphics.backBufferWidth
        val h = Gdx.graphics.backBufferHeight
        val pm = app.renderToPixmap(w, h)
        val name = "ketten-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".png"
        val file = File("../build/screenshots", name).absoluteFile
        file.parentFile.mkdirs()
        PixmapIO.writePNG(Gdx.files.absolute(file.path), pm, Deflater.DEFAULT_COMPRESSION, true)
        pm.dispose()
        log("screenshot ${file.path}")
    }

    private fun log(msg: String) = Gdx.app.log("KETTEN", msg)
}
