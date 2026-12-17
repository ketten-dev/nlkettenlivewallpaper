package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.GdxRuntimeException

/** Step 3 of the render pipeline (SDD §4.2): intensity FBO -> palette colours with glow, scaled up by an exact integer. */
class PalettePass : Disposable {
    private val shader = ShaderProgram(
        Gdx.files.internal("shaders/palette.vert"), Gdx.files.internal("shaders/palette.frag")
    ).also { if (!it.isCompiled) throw GdxRuntimeException("palette shader: " + it.log) }
    private val batch = SpriteBatch(1, shader)
    private val paletteTexture: Texture

    init {
        val pm = Pixmap(Palette.RGBA.size, 1, Pixmap.Format.RGBA8888)
        for (i in Palette.RGBA.indices) pm.drawPixel(i, 0, Palette.RGBA[i])
        paletteTexture = Texture(pm).apply { setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest) }
        pm.dispose()
    }

    /** Draws [intensity] (artW×artH) to the bound framebuffer of outW×outH pixels. */
    fun draw(intensity: Texture, artW: Int, artH: Int, pixelSize: Int, outW: Int, outH: Int) {
        Gdx.gl.glViewport(0, 0, outW, outH)
        batch.projectionMatrix.setToOrtho2D(0f, 0f, outW.toFloat(), outH.toFloat())
        batch.disableBlending()
        batch.begin()
        paletteTexture.bind(1)
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
        shader.setUniformi("u_palette", 1)
        shader.setUniformf("u_artSize", artW.toFloat(), artH.toFloat())
        shader.setUniformf("u_pixelSize", pixelSize.toFloat())
        batch.draw(intensity, 0f, 0f, outW.toFloat(), outH.toFloat())
        batch.end()
    }

    override fun dispose() {
        batch.dispose()
        shader.dispose()
        paletteTexture.dispose()
    }
}
