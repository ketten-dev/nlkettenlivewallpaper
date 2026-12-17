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
    private var parts = IntArray(7)

    /** Light sources for the vegetation (phase 4): x, d, h per LED. */
    var ledPositions = FloatArray(0)
        private set
    private var artW = 0
    private var artH = 0

    /** Pad positions per vegetation layer of the current board (for phase 4). */
    var layerPads: Array<FloatArray> = emptyArray()

    /** Daylight of the time mode (SDD §6.6): dims the board and the bodies, not the LEDs and their light. */
    var daylight = 1f
    var traceEnds = FloatArray(0)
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
        parts = g.parts
        ledPositions = g.ledPositions
        traceEnds = g.traceEnds
        Gdx.app.log("KETTEN", "PCB ${w}x$h: ${g.vertices.size / PcbGenerator.FLOATS_PER_VERTEX} vertices")
    }

    /** The board and the LED glow (added to what lies under it). [deltaX], [deltaY]: Δ in whole art pixels. */
    fun drawBoard(deltaX: Float, deltaY: Float, leds: Boolean) {
        drawRange(deltaX, deltaY, 0, parts[PcbGeometry.GLOW], light = daylight)
        if (leds) {
            Gdx.gl.glEnable(GL20.GL_BLEND)
            Gdx.gl.glBlendFunc(GL20.GL_ONE, GL20.GL_ONE)
            drawRange(deltaX, deltaY, parts[PcbGeometry.GLOW], parts[PcbGeometry.BACK] - parts[PcbGeometry.GLOW], blend = true)
            Gdx.gl.glDisable(GL20.GL_BLEND)
        }
    }

    /** Component bodies behind plant layer 2 (all of them stand in front of layer 1). */
    fun drawBack(deltaX: Float, deltaY: Float) {
        drawRange(deltaX, deltaY, parts[PcbGeometry.BACK], parts[PcbGeometry.FRONT] - parts[PcbGeometry.BACK], light = daylight)
    }

    /** Bodies in front of plant layer 2 and the LEDs (on or off): drawn after that layer (phase 4). */
    fun drawFront(deltaX: Float, deltaY: Float, leds: Boolean) {
        drawRange(deltaX, deltaY, parts[PcbGeometry.FRONT], parts[PcbGeometry.LED_ON] - parts[PcbGeometry.FRONT], light = daylight)
        if (leds) {
            drawRange(deltaX, deltaY, parts[PcbGeometry.LED_ON], parts[PcbGeometry.LED_OFF] - parts[PcbGeometry.LED_ON])
            Gdx.gl.glEnable(GL20.GL_BLEND)
            Gdx.gl.glBlendFunc(GL20.GL_ONE, GL20.GL_ONE)
            drawRange(deltaX, deltaY, parts[PcbGeometry.HALO], parts[PcbGeometry.END] - parts[PcbGeometry.HALO], blend = true)
            Gdx.gl.glDisable(GL20.GL_BLEND)
        } else {
            drawRange(deltaX, deltaY, parts[PcbGeometry.LED_OFF], parts[PcbGeometry.HALO] - parts[PcbGeometry.LED_OFF], light = daylight)
        }
    }

    private fun drawRange(deltaX: Float, deltaY: Float, offset: Int, count: Int, blend: Boolean = false, light: Float = 1f) {
        val m = mesh ?: return
        if (count <= 0) return
        if (!blend) Gdx.gl.glDisable(GL20.GL_BLEND)
        shader.bind()
        shader.setUniformMatrix("u_projTrans", projection)
        shader.setUniformf("u_vp0", DepthModel.VP_X * artW, DepthModel.VP_Y * artH)
        shader.setUniformf("u_delta", deltaX, deltaY)
        shader.setUniformf("u_light", light)
        m.render(shader, GL20.GL_TRIANGLES, offset, count)
    }

    override fun dispose() {
        mesh?.dispose()
        shader.dispose()
    }
}
