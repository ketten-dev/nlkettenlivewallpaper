package nl.ketten.livewallpaper

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import java.time.LocalDateTime

/**
 * Shared by all platforms. Renders on request only (SDD §2.1, §7) through the pipeline of SDD §4.2.
 * Scene: PCB with depth model and launcher swipe (phase 3), vegetation growing with the clock (phase 4), HUD block.
 */
class KettenWallpaperApp(private val platform: PlatformBridge) : ApplicationAdapter(), WallpaperEvents {

    /** Frames rendered since start. Written on the GL thread only; read by the frame log (REQ-16). */
    @Volatile
    var framesRendered = 0L
        private set

    @Volatile private var batteryPercent = -1
    @Volatile private var visible = true
    @Volatile private var framesAtHide = 0L
    @Volatile private var framesAtTick = 0L

    /** Launcher swipe 0..1 (SDD §3.1). Launchers that send no offsets leave it at 0.5. */
    var homeOffsetX = 0.5f
        private set

    /** Gyro horizon −1..1 (SDD §3.1). 0 while the gyro is off; the gyro arrives in phase 8. */
    var horizonX = 0f
    var horizonY = 0f

    /** True while the wallpaper picker shows the preview. */
    var isPreview = false
        private set

    // Overrides for the desktop preview and frame export. Settings take over on Android in phase 6.
    /** null = AUTO from the screen density (SDD §3.3). */
    var pixelSizeOverride: Int? = null
    var hudPosition = HudPosition.LOW
    /** null = live clock. */
    var fixedTime: LocalDateTime? = null
    var testPattern = false

    /** null = growth from the clock (SDD §6.1); otherwise a fixed g (desktop key G, frame export). */
    var growthOverride: Float? = null

    /** Render tests of the free zone (REQ-06): leave the HUD out. */
    var hudHidden = false

    /** Growth g and growth day of the current state; refreshed with the texts (minute tick, resume, settings). */
    var growth = 1f
        private set
    var dayKey = 0
        private set

    /** The two LEDs on the PCB (setting `leds_enabled`, SDD §3.3; the settings screen follows in phase 6). */
    var ledsOn = true

    private var pipeline: RenderPipeline? = null
    private var screenWidth = 0
    private var screenHeight = 0

    fun pixelSize(): Int = pixelSizeOverride ?: PixelGrid.autoPixelSize(Gdx.graphics.density)

    override fun create() {
        Gdx.graphics.isContinuousRendering = false
        pipeline = RenderPipeline().also {
            it.create()
            it.onVegetationReady = { if (visible) Gdx.graphics.requestRendering() }
        }
        screenWidth = Gdx.graphics.backBufferWidth
        screenHeight = Gdx.graphics.backBufferHeight
        configure(screenWidth, screenHeight)
        refreshTexts()
        platform.attach(this)
        Gdx.app.log(TAG, "created, continuous rendering = ${Gdx.graphics.isContinuousRendering}")
        Gdx.graphics.requestRendering()
    }

    override fun resize(width: Int, height: Int) {
        screenWidth = Gdx.graphics.backBufferWidth
        screenHeight = Gdx.graphics.backBufferHeight
        configure(screenWidth, screenHeight)
        Gdx.graphics.requestRendering()
    }

    override fun render() {
        framesRendered++
        val p = pipeline ?: return
        p.renderIntensity(deltaX(p), deltaY(p), ledsOn)
        p.renderPalette()
    }

    /** Δ of the depth model (SDD §5.2). In the wallpaper picker the swipe is neutral. */
    private fun deltaX(p: RenderPipeline) = DepthModel.deltaX(p.artWidth, horizonX, if (isPreview) 0.5f else homeOffsetX)
    private fun deltaY(p: RenderPipeline) = DepthModel.deltaY(p.artHeight, horizonY)

    override fun resume() {
        refreshTexts()
        Gdx.graphics.requestRendering()
    }

    override fun dispose() {
        pipeline?.dispose()
        pipeline = null
    }

    /** Apply changed overrides (desktop keys). GL thread. */
    fun settingsChanged() {
        configure(screenWidth, screenHeight)
        refreshTexts()
        Gdx.graphics.requestRendering()
    }

    /**
     * Render one frame of [width]×[height] off-screen with the current overrides and return it
     * (row 0 = bottom). For the desktop export and render tests; GL thread; caller disposes.
     */
    fun renderToPixmap(width: Int, height: Int): Pixmap {
        val p = pipeline ?: throw IllegalStateException("not created")
        configure(width, height)
        refreshTexts()
        p.awaitVegetation()
        p.renderIntensity(deltaX(p), deltaY(p), ledsOn)
        lastVegetationTop = p.vegetationTop(deltaY(p))
        lastLedPoints = p.ledLightPoints(deltaX(p), deltaY(p)).copyOf()
        lastLedRadius = p.ledLightRadius
        val target = FrameBuffer(Pixmap.Format.RGBA8888, width, height, false)
        target.begin()
        p.renderPalette()
        val pixmap = Pixmap.createFromFrameBuffer(0, 0, width, height)
        target.end()
        target.dispose()
        configure(screenWidth, screenHeight)
        return pixmap
    }

    /** Of the last [renderToPixmap], in art px: highest vegetation row, LED light points and their reach. */
    var lastVegetationTop = -1f
        private set
    var lastLedPoints = FloatArray(4)
        private set
    var lastLedRadius = 0f
        private set

    private fun configure(w: Int, h: Int) {
        val p = pipeline ?: return
        p.testPattern = testPattern
        p.drawHud = !hudHidden
        p.configure(w, h, pixelSize(), hudPosition)
    }

    // ---- WallpaperEvents: may arrive on any thread ----

    override fun batteryChanged(percent: Int) {
        if (percent == batteryPercent) return
        batteryPercent = percent
        onGlThread { refreshTexts() }
    }

    override fun timeChanged() {
        val now = framesRendered
        Gdx.app.log(TAG, "frames since previous time event: ${now - framesAtTick}")
        framesAtTick = now
        onGlThread { refreshTexts() }
    }

    override fun visibilityChanged(visible: Boolean) {
        if (visible == this.visible) return
        this.visible = visible
        if (visible) {
            Gdx.app.log(TAG, "visible; frames rendered while hidden: ${framesRendered - framesAtHide}")
            onGlThread { refreshTexts() }
        } else {
            framesAtHide = framesRendered
            Gdx.app.log(TAG, "hidden; rendering stops")
        }
    }

    // ---- Called by the Android wallpaper adapter, on the GL thread ----

    /** Launcher swipe: one render per offset event, then back to the render tier (SDD §7). */
    fun homeOffsetChanged(xOffset: Float) {
        val v = if (xOffset.isNaN()) 0.5f else xOffset.coerceIn(0f, 1f)
        if (v == homeOffsetX) return
        homeOffsetX = v
        if (visible) Gdx.graphics.requestRendering()
    }

    fun previewChanged(preview: Boolean) {
        if (preview == isPreview) return
        isPreview = preview
        if (visible) Gdx.graphics.requestRendering()
    }

    private fun onGlThread(block: () -> Unit) {
        Gdx.app.postRunnable { block() }
        // Never wake the GPU while hidden: the runnable then waits for the next visible frame.
        if (visible) Gdx.graphics.requestRendering()
    }

    private fun refreshTexts() {
        val now = fixedTime ?: LocalDateTime.now()
        growth = growthOverride ?: GrowthClock.growth(now)
        dayKey = GrowthClock.dayKey(now)
        pipeline?.let {
            it.growth = growth
            it.setDay(dayKey)
        }
        pipeline?.hud?.setTexts(
            HudFormat.time(now.toLocalTime()),
            HudFormat.date(now.toLocalDate(), platform.languageCode()),
            HudFormat.battery(batteryPercent)
        )
    }

    companion object {
        const val TAG = "KETTEN"
    }
}
