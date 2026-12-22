package nl.ketten.livewallpaper.lwjgl3

import com.badlogic.gdx.ApplicationListener
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.PixmapIO
import nl.ketten.livewallpaper.KettenWallpaperApp
import java.io.File
import java.util.zip.Deflater

/**
 * `--export spec.json --out <dir>` and `--render-tests <dir>` (SDD §10, §11): render each frame
 * off-screen, write it as PNG, optionally run [RenderChecks], then exit.
 */
class FrameExporter(
    private val app: KettenWallpaperApp,
    private val frames: List<FrameSpec>,
    private val outDir: File,
    private val runChecks: Boolean,
) : ApplicationListener by app {
    var failedFrames = 0
        private set
    private var done = false

    override fun render() {
        if (done) return
        done = true
        outDir.mkdirs()
        val report = StringBuilder()
        val keep = HashMap<String, com.badlogic.gdx.graphics.Pixmap>()
        val coverage = HashMap<String, Int>()
        for (spec in frames) {
            app.pixelSizeOverride = spec.pixelSize
            app.hudPosition = spec.hud
            app.fixedTime = spec.time
            app.testPattern = spec.pattern
            app.batteryChanged(spec.battery, spec.charging)
            app.tapOverride = spec.tap?.toFloatArray()
            app.homeOffsetChanged(spec.swipe)
            app.horizonX = spec.horizonX
            app.horizonY = spec.horizonY
            app.ledsOn = spec.leds
            app.ledsOut = spec.ledsOut
            app.climbOverride = spec.climb
            app.growthOverride = spec.growth
            app.hudHidden = spec.hudHidden
            app.hudEnabled = spec.hudEnabled
            app.plantStyle = spec.plantStyle
            app.seasonOverride = spec.season
            app.biome = spec.biome
            app.windEnabled = spec.wind
            app.particlesEnabled = spec.particles
            app.animationTimeOverride = spec.windTime.toDouble()
            app.contactText = spec.contact
            app.locked = spec.locked
            app.hudOnLockscreen = spec.hudOnLockscreen
            app.previewTime = if (spec.preview) spec.time.hour * 60 + spec.time.minute else null
            app.previewDate = null
            val pixmap = app.renderToPixmap(spec.width, spec.height)
            val p = app.pixelSize()
            val vegTop = app.lastVegetationTop
            val leds = app.lastLedPoints
            val ledR = app.lastLedRadius
            val shadow = app.lastHudShadow
            PixmapIO.writePNG(Gdx.files.absolute(File(outDir, spec.name + ".png").absolutePath), pixmap, Deflater.BEST_SPEED, true)
            if (runChecks) {
                val failures = ArrayList(RenderChecks.check(pixmap, spec, p, vegTop, shadow))
                spec.motionOf?.let { ref ->
                    val neutral = keep[ref]
                    if (neutral == null) failures += "neutral frame $ref missing" else failures += RenderChecks.compareMotion(neutral, pixmap, spec, p, leds, ledR, shadow)
                }
                spec.windOf?.let { ref ->
                    val other = keep[ref]
                    if (other == null) failures += "frame $ref missing" else failures += RenderChecks.compareWind(other, pixmap, spec)
                }
                spec.hudTopOf?.let { ref ->
                    val other = keep[ref]
                    if (other == null) failures += "frame $ref missing" else failures += RenderChecks.compareHudTop(other, pixmap, spec, shadow)
                }
                spec.sameAs?.let { ref ->
                    val other = keep[ref]
                    if (other == null) failures += "frame $ref missing" else failures += RenderChecks.compareSame(other, pixmap)
                }
                spec.coverageGroup?.let { group ->
                    val c = RenderChecks.coverage(pixmap)
                    val prev = coverage[group]
                    if (prev != null && c <= prev) failures += "REQ-05: vegetation did not grow ($c pixels, before $prev)"
                    coverage[group] = c
                }
                if (failures.isEmpty()) {
                    report.append("PASS ").append(spec.name).append('\n')
                } else {
                    failedFrames++
                    report.append("FAIL ").append(spec.name).append('\n')
                    failures.forEach { report.append("     ").append(it).append('\n') }
                }
            }
            if (frames.any { it.motionOf == spec.name || it.sameAs == spec.name || it.windOf == spec.name || it.hudTopOf == spec.name }) keep[spec.name] = pixmap else pixmap.dispose()
        }
        keep.values.forEach { it.dispose() }
        if (runChecks) {
            val summary = "${frames.size - failedFrames}/${frames.size} frames pass (REQ-01, -02, -03, -05, -06, -07, -11, -12, -13, -23, -24, -25)"
            report.append(summary).append('\n')
            File(outDir, "report.txt").writeText(report.toString())
            Gdx.app.log("KETTEN", "render tests: $summary; report in ${File(outDir, "report.txt").absolutePath}")
        } else {
            Gdx.app.log("KETTEN", "exported ${frames.size} frames to ${outDir.absolutePath}")
        }
        Gdx.app.exit()
    }
}
