package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.GdxRuntimeException

/**
 * The light at the end of the avenue: a dome of LED dots on the horizon and a haze around it, against which the far
 * trees stand out as silhouettes. The haze ends at exactly 0, so the sky above it stays off on AMOLED.
 */
class SkyRenderer : Disposable {
    private val shader = ShaderProgram(Gdx.files.internal("shaders/sky.vert"), Gdx.files.internal("shaders/sky.frag"))
        .also { if (!it.isCompiled) throw GdxRuntimeException("sky shader: " + it.log) }
    private val quad = Mesh(true, 4, 6, VertexAttribute(VertexAttributes.Usage.Position, 2, "a_position")).apply {
        setVertices(floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f))
        setIndices(shortArrayOf(0, 1, 2, 0, 2, 3))
    }

    /** Brightness of the lamp (LedLights.avenue(−1)). */
    var on = 1f

    /** All sizes in screen pixels; [shiftX], [shiftY]: displacement of the horizon. [growth] g lets the dome rise. */
    fun draw(w: Int, h: Int, shiftX: Float, shiftY: Float, light: Float, growth: Float, shadowRects: FloatArray, shadowCount: Int) {
        Gdx.gl.glDisable(GL20.GL_BLEND)
        shader.bind()
        shader.setUniformf("u_centre", DepthModel.VP_X * w + shiftX, DepthModel.VP_Y * h + shiftY)
        val unit = minOf(w.toFloat(), 0.5f * h)
        shader.setUniformf("u_haze", 0.8f * w, 0.3f * h)
        shader.setUniformf("u_radius", unit * (0.10f + 0.07f * growth))
        shader.setUniformf("u_cell", unit * 0.0115f)
        shader.setUniformf("u_light", light)
        shader.setUniformf("u_on", on)
        shader.setUniform4fv("u_shadow", shadowRects, 0, shadowRects.size)
        shader.setUniformf("u_shadowN", shadowCount.toFloat())
        shader.setUniformf("u_shadowFeather", VegetationRenderer.SHADOW_FEATHER * unit / 540f)
        shader.setUniformf("u_shadowDim", VegetationRenderer.SHADOW_DIM)
        quad.render(shader, GL20.GL_TRIANGLES)
    }

    override fun dispose() {
        quad.dispose()
        shader.dispose()
    }
}
