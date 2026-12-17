package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.GdxRuntimeException

/** Draws the PCB mesh into the intensity FBO. Geometry is rebuilt only when the art size changes. */
class PcbRenderer(private val generator: PcbGenerator = PcbGenerator()) : Disposable {
    private val shader = ShaderProgram(
        Gdx.files.internal("shaders/pcb.vert"), Gdx.files.internal("shaders/pcb.frag")
    ).also { if (!it.isCompiled) throw GdxRuntimeException("pcb shader: " + it.log) }
    private val projection = Matrix4()
    private var mesh: Mesh? = null
    private var frontStart = 0
    private var indexCount = 0
    private var artW = 0
    private var artH = 0

    /** Pad positions per vegetation layer of the current board (for phase 4). */
    var layerPads: Array<FloatArray> = emptyArray()
        private set

    fun resize(w: Int, h: Int) {
        if (w == artW && h == artH && mesh != null) return
        artW = w
        artH = h
        projection.setToOrtho2D(0f, 0f, w.toFloat(), h.toFloat())
        val g = generator.generate(w, h)
        mesh?.dispose()
        mesh = Mesh(
            true, g.vertices.size / PcbGenerator.FLOATS_PER_VERTEX, g.indices.size,
            VertexAttribute(VertexAttributes.Usage.Position, 2, "a_position"),
            VertexAttribute(VertexAttributes.Usage.Generic, 1, "a_depth"),
            VertexAttribute(VertexAttributes.Usage.Generic, 2, "a_offset"),
            VertexAttribute(VertexAttributes.Usage.Generic, 1, "a_intensity"),
        ).apply {
            setVertices(g.vertices)
            setIndices(g.indices)
        }
        layerPads = g.layerPads
        frontStart = g.frontIndexStart
        indexCount = g.indices.size
        Gdx.app.log("KETTEN", "PCB ${w}x$h: ${g.vertices.size / PcbGenerator.FLOATS_PER_VERTEX} vertices")
    }

    /** The board and the component bodies behind plant layer 2. [deltaX], [deltaY]: Δ in whole art pixels. */
    fun drawBoard(deltaX: Float, deltaY: Float) = drawRange(deltaX, deltaY, 0, frontStart)

    /** Component bodies in front of plant layer 2: drawn after that layer (phase 4), so plants do not cover them. */
    fun drawFront(deltaX: Float, deltaY: Float) = drawRange(deltaX, deltaY, frontStart, indexCount - frontStart)

    private fun drawRange(deltaX: Float, deltaY: Float, offset: Int, count: Int) {
        val m = mesh ?: return
        if (count <= 0) return
        Gdx.gl.glDisable(GL20.GL_BLEND)
        shader.bind()
        shader.setUniformMatrix("u_projTrans", projection)
        shader.setUniformf("u_vp0", DepthModel.VP_X * artW, DepthModel.VP_Y * artH)
        shader.setUniformf("u_delta", deltaX, deltaY)
        m.render(shader, GL20.GL_TRIANGLES, offset, count)
    }

    override fun dispose() {
        mesh?.dispose()
        shader.dispose()
    }
}
