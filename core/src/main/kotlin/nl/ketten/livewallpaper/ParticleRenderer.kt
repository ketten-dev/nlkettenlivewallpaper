package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.GdxRuntimeException

/** Draws the [ParticleSystem] into the intensity FBO, added to the scene. Allocates nothing per frame. */
class ParticleRenderer(val system: ParticleSystem = ParticleSystem()) : Disposable {
    private val shader = ShaderProgram(
        Gdx.files.internal("shaders/particle.vert"), Gdx.files.internal("shaders/particle.frag")
    ).also { if (!it.isCompiled) throw GdxRuntimeException("particle shader: " + it.log) }
    private val vertices = FloatArray(system.capacity * 24)
    private val mesh = Mesh(
        false, system.capacity * 4, system.capacity * 6,
        VertexAttribute(VertexAttributes.Usage.Position, 2, "a_position"),
        VertexAttribute(VertexAttributes.Usage.Generic, 2, "a_uv"),
        VertexAttribute(VertexAttributes.Usage.Generic, 2, "a_data"),
    ).apply {
        setIndices(ShortArray(system.capacity * 6) { j ->
            val q = j / 6
            (q * 4 + intArrayOf(0, 1, 2, 0, 2, 3)[j % 6]).toShort()
        })
    }
    private val projection = Matrix4()

    /** The leaf sprites of the atlas in normalized coordinates (x, y, w, h each), for falling leaves. */
    private val leaves = FloatArray(16).also { a ->
        VegAtlas.LEAVES.take(4).forEachIndexed { i, s ->
            a[4 * i] = s.x.toFloat() / VegAtlas.WIDTH; a[4 * i + 1] = s.y.toFloat() / VegAtlas.HEIGHT
            a[4 * i + 2] = s.w.toFloat() / VegAtlas.WIDTH; a[4 * i + 3] = s.h.toFloat() / VegAtlas.HEIGHT
        }
    }

    fun draw(artW: Int, artH: Int, atlas: Texture) {
        if (!system.active) return
        val n = system.fill(vertices, leaves)
        if (n == 0) return
        mesh.setVertices(vertices, 0, n * 24)
        projection.setToOrtho2D(0f, 0f, artW.toFloat(), artH.toFloat())
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_ONE, GL20.GL_ONE)
        atlas.bind(0)
        shader.bind()
        shader.setUniformMatrix("u_projTrans", projection)
        shader.setUniformi("u_atlas", 0)
        mesh.render(shader, GL20.GL_TRIANGLES, 0, n * 6)
        Gdx.gl.glDisable(GL20.GL_BLEND)
    }

    override fun dispose() {
        mesh.dispose()
        shader.dispose()
    }
}
