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

    /** Gyro horizon −1..1 (SDD §3.1). 0 while the gyro is off; on Android the GyroController pushes it. */
    var horizonX = 0f
    var horizonY = 0f

    /** True while the wallpaper picker shows the preview. */
    var isPreview = false
        private set

    // Overrides for the desktop preview and frame export. Settings take over on Android in phase 6.
    /** null = AUTO from the screen density (SDD §3.3). */
    var pixelSizeOverride: Int? = null
    var hudPosition = HudPosition.MIDDLE

    /** Flowing lines or pixels (setting `plant_style`). */
    var plantStyle = PlantStyle.FLOWING

    /** Logo, clock, date and battery (setting `hud_enabled`). */
    var hudEnabled = true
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

    /** All lamps on the board; only the desktop and the render tests switch them off together. */
    var ledsOn = true

    /** Which LEDs the user tapped out (bits as in [LedLights.out]). */
    @Volatile var ledsOut = 0

    /** What a touch does (settings `touch_ring`, `touch_leds`). */
    @Volatile var touchRing = true
    @Volatile var touchLeds = true

    /** Wind and season particles (settings `wind_enabled`, `particles_enabled`; SDD §3.3). */
    var windEnabled = true
    var particlesEnabled = true

    /** Night dimming 0 … 0.7 (setting `night_dim`). */
    var nightDim = SceneClock.NIGHT_DIM_DEFAULT

    /** null = AUTO, the season from the date (setting `season_mode`). */
    var seasonOverride: Season? = null

    /** Season and time mode of the current state; refreshed with the texts. */
    var season = Season.WINTER
        private set
    var timeMode = TimeMode.DAY
        private set

    /** Hanging amber charms (setting `amber_hangers`). */
    var amberHangers = AmberHangers.FEW

    /** Landscape (setting `biome`); a change regenerates the vegetation. */
    var biome = Biome.LOW_VEGETATION

    /** Optional line under the battery (setting `contact_text`). */
    var contactText = ""

    /** Show time, date and battery on the lock screen too (setting `hud_on_lockscreen`, SDD §5.4). */
    var hudOnLockscreen = false

    /** True while the keyguard is up; the desktop toggles it with a key. */
    var locked = false

    /** Preview overrides (settings `preview_time`, `preview_date`): minutes and day of the year, null = live. */
    var previewTime: Int? = null
    var previewDate: Int? = null

    /** Lowest edge of the display cutout at the top, screen px (free zone 2). */
    var cutoutTopPx = 0

    /** The settings as last applied, to see what changed. */
    private var applied: WallpaperSettings? = null

    /** Takes over the user's settings (SDD §3.3). GL thread. Returns true if the scene must be set up again. */
    fun applySettings(s: WallpaperSettings): Boolean {
        val prev = applied
        applied = s
        pixelSizeOverride = s.pixelSize
        hudPosition = s.hudPosition
        hudEnabled = s.hudEnabled
        plantStyle = s.plantStyle
        ledsOut = s.ledsOut
        touchRing = s.touchRing
        touchLeds = s.touchLeds
        windEnabled = s.windEnabled
        particlesEnabled = s.particlesEnabled
        nightDim = s.nightDim
        seasonOverride = s.seasonMode
        amberHangers = s.amberHangers
        biome = s.biome
        maxFps = s.maxFps
        contactText = s.contactText
        hudOnLockscreen = s.hudOnLockscreen
        previewTime = s.previewTime
        previewDate = s.previewDate
        return prev == null || prev.pixelSize != s.pixelSize || prev.hudPosition != s.hudPosition || prev.amberHangers != s.amberHangers || prev.biome != s.biome
    }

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
        applySettings(platform.settings().sanitized())
        pipeline?.lights?.let { it.out = ledsOut; it.snap() }
        locked = platform.keyguardLocked()
        cutoutTopPx = platform.cutoutTopPx()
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

    /** Frame export: the animation time of the frame (wind phase); null = running time. */
    var animationTimeOverride: Double? = null

    /** Frame ceiling while animating (setting `max_fps`: 15, 20 or 30). */
    var maxFps = 20

    private var lastFrameNanos = 0L

    override fun render() {
        framesRendered++
        val p = pipeline ?: return
        p.windOn = windEnabled
        p.particlesOn = particlesEnabled
        p.plantStyle = plantStyle
        p.hudOn = hudEnabled
        p.charging = charging
        // Animation (SDD §7): time runs only while frames are drawn, steps capped at 0.1 s.
        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0f else ((now - lastFrameNanos) / 1e9f).coerceIn(0f, 0.1f)
        lastFrameNanos = now
        p.lights.out = ledsOut
        if (p.animated) p.step(dt)
        p.renderIntensity(deltaX(p), deltaY(p), ledsOn)
        p.renderPalette()
        if (visible && p.animated) platform.requestFrameIn(1000L / maxFps.coerceIn(15, 30))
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
    fun overridesChanged() {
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
        p.windOn = windEnabled
        p.particlesOn = particlesEnabled
        p.plantStyle = plantStyle
        p.hudOn = hudEnabled
        p.charging = charging
        animationTimeOverride?.let { p.windTime = it }
        p.lights.out = ledsOut
        p.lights.snap()
        climbOverride?.let { c -> for (i in 0..2) { p.lights.climb[i] = c[i]; if (i < 2) p.lights.level[i] = minOf(1f, 5f * c[i]) } }
        val t = tapOverride
        if (t != null) p.tap(t[0] * width, t[1] * height, t[2]) else p.tap(0f, 0f, -1f)
        p.renderIntensity(deltaX(p), deltaY(p), ledsOn)
        lastVegetationTop = p.vegetationTop(deltaY(p))
        lastLedPoints = p.ledLightPoints(deltaX(p), deltaY(p)).copyOf()
        lastLedRadius = p.ledLightRadius
        lastHudShadow = p.hudShadowPixels()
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

    /** Of the last [renderToPixmap]: the HUD shadow rectangles in output pixels (x0 y0 x1 y1, row 0 = bottom). */
    var lastHudShadow = FloatArray(0)
        private set

    private fun configure(w: Int, h: Int) {
        val p = pipeline ?: return
        p.testPattern = testPattern
        p.drawHud = !hudHidden
        // Free zone 2 (SDD §5.3): at least the top 48 dp (0.055h), more below a deep cutout.
        // The scene runs to the top edge, behind status bar and camera (owner, 18-12-2026).
        p.configure(w, h, pixelSize(), hudPosition, amberHangers, VegetationGenerator.TOP_MARGIN, biome)
    }

    // ---- WallpaperEvents: may arrive on any thread ----

    /** On the charger: the energy runs faster through the board. */
    @Volatile
    private var charging = false

    override fun batteryChanged(percent: Int, charging: Boolean) {
        if (percent == batteryPercent && charging == this.charging) return
        batteryPercent = percent
        this.charging = charging
        onGlThread { refreshTexts() }
    }

    override fun tapped(x: Int, y: Int) {
        if (!visible || !(touchRing || touchLeds)) return
        onGlThread {
            val p = pipeline ?: return@onGlThread
            val sx = x.toFloat()
            val sy = (screenHeight - y).toFloat()
            if (touchLeds && ledsOn && !locked) toggleLed(p.ledAt(sx, sy, deltaX(p), deltaY(p)))
            if (touchRing) p.tap(sx, sy)
        }
    }

    @Volatile private var ledsBefore = 0
    @Volatile private var ledToggleNanos = 0L

    private fun toggleLed(i: Int) {
        if (i < 0) return
        val now = System.nanoTime()
        if (now - ledToggleNanos > UNDO_NANOS) ledsBefore = ledsOut
        ledToggleNanos = now
        ledsOut = ledsOut xor (1 shl i)
        platform.saveLedsOut(ledsOut)
    }

    /**
     * The wallpaper also gets the touches meant for an icon above it. If it disappears right after a lamp was tapped,
     * the tap opened an app (or switched the screen off), so the lamps go back to how they were.
     */
    private fun undoAccidentalToggle() {
        if (ledToggleNanos == 0L || System.nanoTime() - ledToggleNanos > UNDO_NANOS) return
        ledToggleNanos = 0L
        ledsOut = ledsBefore
        platform.saveLedsOut(ledsOut)
    }

    /** Frame export: the three lamps halfway their fade; null = settled. */
    var climbOverride: List<Float>? = null

    /** Frame export: a tap at x, y (fractions of the screen, 0 = bottom) that is so many seconds old; null = none. */
    var tapOverride: FloatArray? = null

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
            val s = platform.settings().sanitized()
            val lock = platform.keyguardLocked()
            onGlThread {
                // A changed setting regenerates what depends on it (same day, same seed otherwise).
                if (applySettings(s)) configure(screenWidth, screenHeight)
                locked = lock
                lastFrameNanos = 0L
                refreshTexts()
            }
        } else {
            undoAccidentalToggle()
            framesAtHide = framesRendered
            Gdx.app.log(TAG, "hidden; rendering stops")
        }
    }

    override fun settingsChanged() {
        val s = platform.settings().sanitized()
        onGlThread {
            if (applySettings(s)) configure(screenWidth, screenHeight)
            refreshTexts()
        }
    }

    override fun horizonChanged(x: Float, y: Float) {
        onGlThread {
            horizonX = x
            horizonY = y
        }
    }

    override fun lockChanged() {
        val lock = platform.keyguardLocked()
        onGlThread {
            locked = lock
            refreshTexts()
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
        val preview = WallpaperSettings(previewTime = previewTime, previewDate = previewDate)
        val now = preview.effectiveNow(fixedTime ?: LocalDateTime.now())
        growth = growthOverride ?: GrowthClock.growth(now)
        dayKey = GrowthClock.dayKey(now)
        timeMode = SceneClock.timeMode(now.toLocalTime())
        season = seasonOverride ?: SceneClock.season(now.toLocalDate())
        pipeline?.let {
            it.growth = growth
            it.setScene(SceneClock.daylight(timeMode, nightDim), season, timeMode)
            it.setDay(dayKey)
        }
        // Lock screen (SDD §5.4): Android shows its own clock there; logo and subtitle stay, nothing jumps.
        val clock = !locked || hudOnLockscreen
        pipeline?.hud?.setTexts(
            if (clock) HudFormat.time(now.toLocalTime()) else "",
            if (clock) HudFormat.date(now.toLocalDate(), platform.languageCode()) else "",
            if (clock) HudFormat.battery(batteryPercent) else "",
            if (clock) contactText else "",
            preview.previewActive,
        )
    }

    companion object {
        const val TAG = "KETTEN"
        private const val UNDO_NANOS = 1_200_000_000L
    }
}
