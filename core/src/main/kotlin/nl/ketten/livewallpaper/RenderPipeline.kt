package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.utils.Disposable

/**
 * Scene pass into an intensity FBO at full screen resolution (the geometry is laid out in art pixels and drawn sharp),
 * then glow and colour (GlowPass), after the original KETTEN artwork.
 * Scene, back to front: PCB, vegetation layer 1, bodies behind layer 2, layer 2, bodies in front of it and the
 * LEDs, layer 3, HUD; optionally the test figure.
 */
class RenderPipeline : Disposable {
    val hud = HudRenderer()
    private val glow = GlowPass()
    private val pattern = TestPattern()
    private val pcb = PcbRenderer()
    private val veg = VegetationRenderer()
    private val particles = ParticleRenderer()
    private val sky = SkyRenderer()
    private val matrix = MatrixPass()
    private var matrixReady = false
    private val drawTile = { i: Int, texel: Float, x: Float, y: Float -> drawLayer(i, matrix, texel, x, y) }
    private var tileDx = 0f
    private var tileDy = 0f
    private var tileLeds = true
    private var timeMode = TimeMode.DAY
    private var daylight = 1f
    private val ledPoints = FloatArray(4)
    private var hudPosition = HudPosition.LOW
    private var amber = AmberHangers.FEW
    private var biome = Biome.LOW_VEGETATION
    private var season = Season.WINTER
    private var topMargin = VegetationGenerator.TOP_MARGIN
    private var dayKey = 0
    private var fbo: FrameBuffer? = null

    var outWidth = 0; private set
    var outHeight = 0; private set
    var pixelSize = 1; private set
    var artWidth = 0; private set
    var artHeight = 0; private set
    var testPattern = false

    /** Growth g of the day cycle (SDD §6.1). */
    var growth = 1f

    /** Wind (SDD §6.3): running animation time in seconds, and whether it blows. */
    var windTime: Double
        get() = veg.windTime
        set(value) { veg.windTime = value; veg.energyTime = value }
    var windOn: Boolean
        get() = veg.windOn
        set(value) { veg.windOn = value }

    /**
     * Light and season of the scene (phase 5): [daylight] of the time mode dims board and plants, [season] changes
     * the vegetation (a new season regenerates it).
     */
    fun setScene(daylight: Float, season: Season, mode: TimeMode) {
        pcb.daylight = daylight
        veg.daylight = daylight
        veg.seasonLight = SceneClock.seasonLight(season)
        val changed = season != this.season || mode != timeMode || daylight != this.daylight
        this.daylight = daylight
        timeMode = mode
        if (season != this.season) {
            this.season = season
            requestVegetation()
        }
        if (changed) resetParticles()
    }

    /** Season particles (setting `particles_enabled`). */
    var particlesOn = true

    /** True while something moves on its own: then the app renders at max_fps (SDD §7). */
    val animated get() = tapAge >= 0f || lights.fading || moving
    private val moving get() = windOn || (particlesOn && particles.system.active)

    /** Advances the animation by [dt] seconds (capped at 0.1 s). */
    fun step(dt: Float) {
        val d = minOf(dt, 0.1f)
        lights.step(d)
        veg.windTime += d
        veg.energyTime += d * (if (charging) CHARGE_SPEED else 1f)
        if (tapAge >= 0f) {
            tapAge += d
            if (tapAge > TAP_SECONDS) tapAge = -1f
        }
        if (particlesOn) particles.system.update(d)
    }

    /** The phone is on the charger: the energy runs faster through the board. */
    var charging = false

    private var tapAge = -1f

    /** The two LEDs and the avenue as lamps you can tap. */
    val lights = LedLights().also { pcb.ledLevel = it.level; veg.ledLevel = it.level; veg.climb = it.climb }

    /** The lamp that a tap at screen position ([x], [y]) means (row 0 = bottom), or −1. */
    fun ledAt(x: Float, y: Float, deltaX: Float, deltaY: Float) =
        LedLights.hit(x / pixelSize, y / pixelSize, ledLightPoints(deltaX, deltaY), artWidth, artHeight)

    /** A tap at screen position ([x], [y]), row 0 = bottom: a ring of light runs over the plants. */
    fun tap(x: Float, y: Float, age: Float = 0f) {
        veg.tapX = x
        veg.tapY = y
        tapAge = age
    }

    private fun resetParticles() {
        if (artWidth <= 0) return
        particles.system.reset(season, biome, timeMode, daylight, artWidth, artHeight, HudLayout.blockBounds(hudPosition, artWidth, artHeight), dayKey.toLong() * 31 + season.ordinal, topMargin)
    }

    /** The HUD shadow in output pixels (x0 y0 x1 y1 per rectangle, row 0 = bottom), for render tests. */
    fun hudShadowPixels(): FloatArray = hud.shadowRects.copyOf(4 * hud.shadowCount)

    /** Draw the HUD block; off only in render tests of the free zone (REQ-06). */
    var drawHud = true

    /** The user's choice: without the HUD its shadow over the plants goes too. */
    var hudOn = true

    /** Flowing lines or pixels; can change from one frame to the next. */
    var plantStyle = PlantStyle.FLOWING
    private var pixels = false

    /** Called on the worker thread when new vegetation is ready. */
    var onVegetationReady: () -> Unit
        get() = veg.onReady
        set(value) { veg.onReady = value }

    fun create() {
        hud.create()
    }

    /** Output size in pixels and art-pixel size. Rebuilds the FBO only when something changed. */
    fun configure(
        outW: Int, outH: Int, pixelSize: Int, hudPosition: HudPosition, amber: AmberHangers = AmberHangers.FEW,
        topMargin: Float = VegetationGenerator.TOP_MARGIN, biome: Biome = Biome.LOW_VEGETATION,
    ) {
        this.biome = biome
        hud.setPosition(hudPosition)
        this.hudPosition = hudPosition
        this.amber = amber
        this.topMargin = topMargin
        if (outW <= 0 || outH <= 0) return
        if (outW == outWidth && outH == outHeight && pixelSize == this.pixelSize && fbo != null) {
            resetParticles()
            requestVegetation()
            return
        }
        outWidth = outW
        outHeight = outH
        this.pixelSize = pixelSize
        artWidth = PixelGrid.artSize(outW, pixelSize)
        artHeight = PixelGrid.artSize(outH, pixelSize)
        fbo?.dispose()
        fbo = FrameBuffer(Pixmap.Format.RGBA8888, outW, outH, false).also {
            it.colorBufferTexture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        }
        glow.resize(outW, outH)
        matrixReady = false
        hud.resize(outW, outH)
        veg.scaleOverride = pixelSize.toFloat()
        pcb.resize(artWidth, artHeight)
        resetParticles()
        Gdx.app.log(TAG, "output ${outW}x$outH, pixelSize $pixelSize, art ${artWidth}x$artHeight")
        requestVegetation()
    }

    /** The growth day (yyyyMMdd); a new day regenerates the vegetation (SDD §6.2). */
    fun setDay(key: Int) {
        if (key == dayKey) return
        dayKey = key
        requestVegetation()
    }

    private fun requestVegetation() {
        if (artWidth <= 0 || dayKey == 0) return
        veg.request(VegetationParams(artWidth, artHeight, hudPosition, dayKey, biome, pcb.layerPads.map { it.toList() }, ledWindows(), amber, traceEnds(), season, topMargin))
    }

    /** Bus ends as x (front plane) and depth s, for the vegetation that grows towards them. */
    private fun traceEnds(): List<Float> {
        val e = pcb.traceEnds
        val vpy = DepthModel.VP_Y * artHeight
        val out = ArrayList<Float>()
        for (i in 0 until e.size / 2) { out += e[2 * i]; out += vpy / e[2 * i + 1] }
        return out
    }

    /** LEDs at neutral Δ as x, y, radius in art px: the lens and its halo, which layer 3 keeps clear of. */
    private fun ledWindows(): List<Float> {
        val p = pcb.ledPositions
        val pts = ledLightPoints(0f, 0f)
        val vpy = DepthModel.VP_Y * artHeight
        val unit = artWidth / 540f
        val out = ArrayList<Float>()
        for (i in 0 until p.size / 3) {
            val s = vpy / p[3 * i + 1]
            out += pts[2 * i]; out += pts[2 * i + 1]; out += (PcbGenerator.LED_HALO_RADIUS + 3f) * unit * s
        }
        return out
    }

    /** Waits for the vegetation of the current scene (frame export, render tests). */
    fun awaitVegetation() = veg.await()

    /** LED light points (art px, x0 y0 x1 y1) for Δ = ([deltaX], [deltaY]): the depth model applied to ledPositions. */
    fun ledLightPoints(deltaX: Float, deltaY: Float): FloatArray {
        val p = pcb.ledPositions
        val vpx = DepthModel.VP_X * artWidth
        val vpy = DepthModel.VP_Y * artHeight
        for (i in 0 until 2) {
            if (p.size < 3 * (i + 1)) { ledPoints[2 * i] = -1e4f; ledPoints[2 * i + 1] = -1e4f; continue }
            val s = vpy / p[3 * i + 1]
            ledPoints[2 * i] = vpx + (p[3 * i] - vpx) * s + DepthModel.displacement(s, deltaX)
            ledPoints[2 * i + 1] = vpy + (p[3 * i + 2] - vpy) * s + DepthModel.displacement(s, deltaY)
        }
        return ledPoints
    }

    /** Reach of the LED light on the plants (SDD §6.2), art px. */
    val ledLightRadius: Float get() = LED_LIGHT_RADIUS * artWidth

    /** Highest art row that vegetation reaches now, for the render checks (REQ-02); −1 without vegetation. */
    fun vegetationTop(deltaY: Float): Float {
        val g = veg.geometry ?: return -1f
        var top = -1f
        for (i in g.layers.indices) {
            val t = g.layers[i].visibleTop(GrowthClock.layerVisible(growth, i))
            if (t.isFinite()) top = maxOf(top, t + DepthModel.displacement(DepthModel.LAYER_DEPTHS[i], deltaY))
        }
        return top
    }

    /** Pad positions per vegetation layer of the current board (for phase 4). */
    val layerPads: Array<FloatArray> get() = pcb.layerPads

    /** Step 1-2: the scene as intensities into the FBO, back to front. [deltaX]/[deltaY]: Δ of the depth model. */
    fun renderIntensity(deltaX: Float, deltaY: Float, leds: Boolean) {
        // The back of KETTEN's relief moves with the deeper layers (owner, 17-12-2026): Δ as a fraction of its range.
        hud.setTilt(deltaX / (0.06f * artWidth), deltaY / (0.03f * artHeight))
        val f = fbo ?: return
        veg.uploadIfReady(artWidth, artHeight)
        tileDx = deltaX
        tileDy = deltaY
        tileLeds = leds
        for (i in veg.rowLight.indices) veg.rowLight[i] = lights.avenue(i)
        sky.on = lights.avenue(-1)
        val t = tapAge / TAP_SECONDS
        veg.tapRadius = if (tapAge < 0f) -1f else outHeight * 0.75f * (1f - (1f - t) * (1f - t))
        veg.tapGain = if (tapAge < 0f) 0f else 1f - t
        pixels = plantStyle == PlantStyle.PIXEL
        if (pixels) {
            // Its texture exists only for those who use this style.
            if (!matrixReady) { matrix.resize(outWidth, outHeight); matrixReady = true }
            matrix.tapX = veg.tapX; matrix.tapY = veg.tapY; matrix.tapRadius = veg.tapRadius; matrix.tapGain = veg.tapGain
            matrix.render(drawTile)
        }
        f.begin()
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        // The energy pulse runs over the board into the trees; it stands with the LEDs and the wind.
        pcb.scale = pixelSize.toFloat()
        pcb.pulse = Avenue.pulse(veg.energyTime)
        pcb.pulseGain = if (leds && windOn) PULSE_BOARD * (if (charging) 1.5f else 1f) * lights.climb[LedLights.AVENUE] else 0f
        sky.draw(outWidth, outHeight, DepthModel.displacement(DepthModel.BOARD_FAR, deltaX) * pixelSize, DepthModel.displacement(DepthModel.BOARD_FAR, deltaY) * pixelSize, daylight, growth,
            hud.shadowRects, if (hudOn) hud.shadowCount else 0)
        pcb.drawBoard(deltaX, deltaY, leds)
        for (i in 0 until DepthModel.MIDDLE) plants(i)
        pcb.drawBack(deltaX, deltaY)
        plants(DepthModel.MIDDLE)
        pcb.drawFront(deltaX, deltaY, leds)
        plants(DepthModel.NEAR)
        if (particlesOn) particles.draw(artWidth, artHeight)
        if (testPattern) pattern.draw(artWidth, artHeight)
        if (drawHud && hudOn) hud.draw()
        f.end()
        glow.computeGlow(f.colorBufferTexture)
    }

    private fun plants(i: Int) = if (pixels) matrix.composite(i) else drawLayer(i)

    private fun drawLayer(i: Int, tiles: MatrixPass? = null, texel: Float = 1f, originX: Float = 0f, originY: Float = 0f) {
        veg.shadowRects = hud.shadowRects
        veg.shadowCount = if (hudOn) hud.shadowCount else 0
        val s = DepthModel.LAYER_DEPTHS[i]
        veg.draw(i, GrowthClock.layerVisible(growth, i), DepthModel.displacement(s, tileDx), DepthModel.displacement(s, tileDy),
            ledLightPoints(tileDx, tileDy), ledLightRadius, tileLeds, tiles, texel, originX, originY)
    }

    /** Output: colour and glow into whatever framebuffer is bound now (the screen or an export target). */
    fun renderPalette() {
        val f = fbo ?: return
        glow.draw(f.colorBufferTexture, outWidth, outHeight)
    }

    override fun dispose() {
        fbo?.dispose()
        hud.dispose()
        glow.dispose()
        pattern.dispose()
        pcb.dispose()
        veg.dispose()
        particles.dispose()
        sky.dispose()
        matrix.dispose()
    }

    private companion object {
        const val TAG = "KETTEN"

        /** R = 0.14 · artW (SDD §6.2). */
        const val LED_LIGHT_RADIUS = 0.14f


        /** How much faster the energy runs on the charger, and how long a tap rings. */
        const val CHARGE_SPEED = 2.6f
        const val TAP_SECONDS = 2.4f
        const val PULSE_BOARD = 1.0f
    }
}
