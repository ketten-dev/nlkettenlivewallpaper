package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.GdxRuntimeException

/**
 * The pixel style of the plants ([PlantStyle.PIXEL]): characters on a grid, after the original KETTEN artwork. All layers are first drawn small, two texels
 * per cell, side by side into one texture (one render target switch per frame); then each is put into the scene as
 * glyphs, at its place between the board and its parts. Far layers have finer cells, so the grid has depth too.
 */
class MatrixPass : Disposable {
    private val shader = ShaderProgram(Gdx.files.internal("shaders/matrix.vert"), Gdx.files.internal("shaders/matrix.frag"))
        .also { if (!it.isCompiled) throw GdxRuntimeException("matrix shader: " + it.log) }
    private val quad = Mesh(true, 4, 6, VertexAttribute(VertexAttributes.Usage.Position, 2, "a_position")).apply {
        setVertices(floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f))
        setIndices(shortArrayOf(0, 1, 2, 0, 2, 3))
    }
    private var fbo: FrameBuffer? = null
    private val tiles = Array(CELLS.size) { IntArray(4) }

    /** Cell size per layer in screen px. */
    val cells = FloatArray(CELLS.size)

    /** Ring of light after a tap: centre and radius in screen px (radius −1 = none) and strength. */
    var tapX = 0f
    var tapY = 0f
    var tapRadius = -1f
    var tapGain = 0f

    fun resize(w: Int, h: Int) {
        val unit = minOf(w.toFloat(), 0.5f * h) / 1080f
        var x = 0
        var y = 0
        var rowH = 0
        var texW = 0
        for (i in CELLS.indices) {
            cells[i] = maxOf(2f, Math.round(CELLS[i] * unit).toFloat())
            val tw = 2 * kotlin.math.ceil(w / cells[i]).toInt()
            val th = 2 * kotlin.math.ceil(h / cells[i]).toInt()
            if (i == CELLS.size / 2) { y += rowH; x = 0; rowH = 0 }
            tiles[i][0] = x; tiles[i][1] = y; tiles[i][2] = tw; tiles[i][3] = th
            x += tw
            rowH = maxOf(rowH, th)
            texW = maxOf(texW, x)
        }
        fbo?.dispose()
        fbo = FrameBuffer(Pixmap.Format.RGBA8888, texW, y + rowH, false).also {
            it.colorBufferTexture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest)
        }
    }

    /** Draws every layer with [draw] (layer, screen px per texel, tile x, tile y) into its own part of the texture. */
    fun render(draw: (Int, Float, Float, Float) -> Unit) {
        val f = fbo ?: return
        f.begin()
        Gdx.gl.glClearColor(0f, 0f, 0f, 0f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST)
        for (i in CELLS.indices) {
            val t = tiles[i]
            Gdx.gl.glViewport(t[0], t[1], t[2], t[3])
            Gdx.gl.glScissor(t[0], t[1], t[2], t[3])
            draw(i, 0.5f * cells[i], t[0].toFloat(), t[1].toFloat())
        }
        Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST)
        f.end()
    }

    /** Width and height in screen px that the tile of [layer] covers (a little more than the screen). */
    fun spanX(layer: Int) = tiles[layer][2] * 0.5f * cells[layer]
    fun spanY(layer: Int) = tiles[layer][3] * 0.5f * cells[layer]

    /** Puts [layer] as glyphs into the framebuffer that is bound now. */
    fun composite(layer: Int) {
        val f = fbo ?: return
        val t = tiles[layer]
        Gdx.gl.glDisable(GL20.GL_BLEND)
        f.colorBufferTexture.bind(0)
        shader.bind()
        shader.setUniformi("u_layers", 0)
        shader.setUniformf("u_size", f.width.toFloat(), f.height.toFloat())
        shader.setUniformf("u_tile", t[0].toFloat(), t[1].toFloat(), t[2].toFloat(), t[3].toFloat())
        shader.setUniformf("u_cell", cells[layer])
        shader.setUniformf("u_detail", if (cells[layer] >= 6f) 1f else 0f)
        shader.setUniformf("u_tap", tapX, tapY, tapRadius)
        shader.setUniformf("u_tapGain", tapGain)
        shader.setUniformf("u_empty", if (layer == DepthModel.NEAR) 1f else 0f)
        quad.render(shader, GL20.GL_TRIANGLES)
    }

    override fun dispose() {
        fbo?.dispose()
        quad.dispose()
        shader.dispose()
    }

    private companion object {
        /** Cell size per layer, back to front, on a screen 1080 px wide. */
        val CELLS = floatArrayOf(4f, 4f, 4f, 5f, 7f, 8f)
    }
}
