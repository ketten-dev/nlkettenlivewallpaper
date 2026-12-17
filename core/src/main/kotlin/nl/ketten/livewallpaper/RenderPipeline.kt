package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.utils.Disposable

/**
 * SDD §4.2: scene pass into an intensity FBO at art resolution, then the palette pass to the output.
 * Scene so far: PCB (phase 3), HUD, and optionally the test figure. Vegetation follows in phase 4.
 */
class RenderPipeline : Disposable {
    val hud = HudRenderer()
    private val palette = PalettePass()
    private val pattern = TestPattern()
    private val pcb = PcbRenderer()
    private var fbo: FrameBuffer? = null

    var outWidth = 0; private set
    var outHeight = 0; private set
    var pixelSize = 1; private set
    var artWidth = 0; private set
    var artHeight = 0; private set
    var testPattern = false

    fun create() {
        hud.create()
    }

    /** Output size in pixels and art-pixel size. Rebuilds the FBO only when something changed. */
    fun configure(outW: Int, outH: Int, pixelSize: Int, hudPosition: HudPosition) {
        hud.setPosition(hudPosition)
        if (outW <= 0 || outH <= 0) return
        if (outW == outWidth && outH == outHeight && pixelSize == this.pixelSize && fbo != null) return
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
    }

    /** Pad positions per vegetation layer of the current board (for phase 4). */
    val layerPads: Array<FloatArray> get() = pcb.layerPads

    /** Step 1-2: the scene as intensities into the FBO, back to front. [deltaX]/[deltaY]: Δ of the depth model. */
    fun renderIntensity(deltaX: Float, deltaY: Float, leds: Boolean) {
        val f = fbo ?: return
        f.begin()
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        pcb.drawBoard(deltaX, deltaY, leds)
        // Phase 4: vegetation layers 1 and 2 go here, before the bodies in front of layer 2, then layer 3.
        pcb.drawFront(deltaX, deltaY, leds)
        if (testPattern) pattern.draw(artWidth, artHeight)
        hud.draw()
        f.end()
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
    }

    private companion object {
        const val TAG = "KETTEN"
    }
}
