package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.utils.Disposable

/**
 * SDD §4.2: scene pass into an intensity FBO at art resolution, then the palette pass to the output.
 * Scene, back to front: PCB, vegetation layer 1, bodies behind layer 2, layer 2, bodies in front of it and the
 * LEDs, layer 3, HUD; optionally the test figure.
 */
class RenderPipeline : Disposable {
    val hud = HudRenderer()
    private val palette = PalettePass()
    private val pattern = TestPattern()
    private val pcb = PcbRenderer()
    private val veg = VegetationRenderer()
    private val ledPoints = FloatArray(4)
    private var hudPosition = HudPosition.LOW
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

    /** Draw the HUD block; off only in render tests of the free zone (REQ-06). */
    var drawHud = true

    /** Called on the worker thread when new vegetation is ready. */
    var onVegetationReady: () -> Unit
        get() = veg.onReady
        set(value) { veg.onReady = value }

    fun create() {
        hud.create()
    }

    /** Output size in pixels and art-pixel size. Rebuilds the FBO only when something changed. */
    fun configure(outW: Int, outH: Int, pixelSize: Int, hudPosition: HudPosition) {
        hud.setPosition(hudPosition)
        this.hudPosition = hudPosition
        if (outW <= 0 || outH <= 0) return
        if (outW == outWidth && outH == outHeight && pixelSize == this.pixelSize && fbo != null) {
            requestVegetation()
            return
        }
        outWidth = outW
        outHeight = outH
        this.pixelSize = pixelSize
        artWidth = PixelGrid.artSize(outW, pixelSize)
        artHeight = PixelGrid.artSize(outH, pixelSize)
        fbo?.dispose()
        fbo = FrameBuffer(Pixmap.Format.RGBA8888, artWidth, artHeight, false).also {
            it.colorBufferTexture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest)
        }
        hud.resize(artWidth, artHeight)
        pcb.resize(artWidth, artHeight)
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
        veg.request(VegetationParams(artWidth, artHeight, hudPosition, dayKey, Biome.LOW_VEGETATION, pcb.layerPads.map { it.toList() }, ledWindows()))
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
        val f = fbo ?: return
        f.begin()
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        veg.uploadIfReady(artWidth, artHeight)
        val light = ledLightPoints(deltaX, deltaY)
        val r = ledLightRadius
        pcb.drawBoard(deltaX, deltaY, leds)
        for (i in 0 until DepthModel.MIDDLE) drawLayer(i, deltaX, deltaY, light, r, leds)
        pcb.drawBack(deltaX, deltaY)
        drawLayer(DepthModel.MIDDLE, deltaX, deltaY, light, r, leds)
        pcb.drawFront(deltaX, deltaY, leds)
        drawLayer(DepthModel.NEAR, deltaX, deltaY, light, r, leds)
        if (testPattern) pattern.draw(artWidth, artHeight)
        if (drawHud) hud.draw()
        f.end()
    }

    private fun drawLayer(i: Int, deltaX: Float, deltaY: Float, light: FloatArray, r: Float, leds: Boolean) {
        val s = DepthModel.LAYER_DEPTHS[i]
        veg.draw(i, GrowthClock.layerVisible(growth, i), DepthModel.displacement(s, deltaX), DepthModel.displacement(s, deltaY), light, r, leds)
    }

    /** Step 3: palette pass into whatever framebuffer is bound now (the screen or an export target). */
    fun renderPalette() {
        val f = fbo ?: return
        palette.draw(f.colorBufferTexture, artWidth, artHeight, pixelSize, outWidth, outHeight)
    }

    override fun dispose() {
        fbo?.dispose()
        hud.dispose()
        palette.dispose()
        pattern.dispose()
        pcb.dispose()
        veg.dispose()
    }

    private companion object {
        const val TAG = "KETTEN"

        /** R = 0.14 · artW (SDD §6.2). */
        const val LED_LIGHT_RADIUS = 0.14f
    }
}
