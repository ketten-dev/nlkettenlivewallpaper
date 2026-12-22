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
    private var ledSplit = IntArray(4)

    /** Brightness per LED (LedLights.level). */
    var ledLevel = floatArrayOf(1f, 1f)

    /** Light sources for the vegetation (phase 4): x, d, h per LED. */
    var ledPositions = FloatArray(0)
        private set
    private var artW = 0
    private var artH = 0

    /** Pad positions per vegetation layer of the current board (for phase 4). */
    var layerPads: Array<FloatArray> = emptyArray()

    /** Daylight of the time mode (SDD §6.6): dims the board and the bodies, not the LEDs and their light. */
    var daylight = 1f

    /** Energy pulse along the traces: its position (Avenue.pulse), strength (0 = none), and screen px per art px. */
    var pulse = 0f
    var pulseGain = 0f
    var scale = 1f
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
        ledSplit = g.ledSplit
        ledPositions = g.ledPositions
        traceEnds = g.traceEnds
        Gdx.app.log("KETTEN", "PCB ${w}x$h: ${g.vertices.size / PcbGenerator.FLOATS_PER_VERTEX} vertices")
    }

    /** The board and the LED glow (added to what lies under it). [deltaX], [deltaY]: Δ in whole art pixels. */
    fun drawBoard(deltaX: Float, deltaY: Float, leds: Boolean) {
        drawRange(deltaX, deltaY, 0, parts[PcbGeometry.GLOW], light = daylight)
        for (i in 0..1) if (leds) drawLight(deltaX, deltaY, i, PcbGeometry.GLOW, 0)
    }

    /** Component bodies behind plant layer 2 (all of them stand in front of layer 1). */
    fun drawBack(deltaX: Float, deltaY: Float) {
        drawRange(deltaX, deltaY, parts[PcbGeometry.BACK], parts[PcbGeometry.FRONT] - parts[PcbGeometry.BACK], light = daylight)
    }

    /** Bodies in front of plant layer 2 and the LEDs (on or off): drawn after that layer (phase 4). */
    fun drawFront(deltaX: Float, deltaY: Float, leds: Boolean) {
        drawRange(deltaX, deltaY, parts[PcbGeometry.FRONT], parts[PcbGeometry.LED_ON] - parts[PcbGeometry.FRONT], light = daylight)
        for (i in 0..1) {
            val on = leds && ledLevel[i] > 0.25f
            val light = if (on) ledLevel[i] else daylight
            drawRange(deltaX, deltaY, ledOffset(i, if (on) PcbGeometry.LED_ON else PcbGeometry.LED_OFF, if (on) 1 else 2),
                ledCount(i, if (on) PcbGeometry.LED_ON else PcbGeometry.LED_OFF, if (on) 1 else 2), light = light)
        }
        // After both bodies: the light in the air lies over them.
        for (i in 0..1) if (leds) drawLight(deltaX, deltaY, i, PcbGeometry.HALO, 3)
    }

    /** LED [i] within [part]; [split] is the index of that part in [ledSplit]. */
    private fun ledOffset(i: Int, part: Int, split: Int) = parts[part] + if (i == 0) 0 else ledSplit[split]
    private fun ledCount(i: Int, part: Int, split: Int) =
        if (i == 0) ledSplit[split] else parts[part + 1] - parts[part] - ledSplit[split]

    /** Added light of LED [i] (glow on the board, halo in the air), as bright as it burns. */
    private fun drawLight(deltaX: Float, deltaY: Float, i: Int, part: Int, split: Int) {
        if (ledLevel[i] <= 0f) return
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_ONE, GL20.GL_ONE)
        drawRange(deltaX, deltaY, ledOffset(i, part, split), ledCount(i, part, split), blend = true, light = ledLevel[i])
        Gdx.gl.glDisable(GL20.GL_BLEND)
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
        shader.setUniformf("u_vpy", (DepthModel.VP_Y * artH + deltaY) * scale)
        shader.setUniformf("u_pulse", pulse)
        shader.setUniformf("u_pulseGain", pulseGain)
        m.render(shader, GL20.GL_TRIANGLES, offset, count)
    }

    override fun dispose() {
        mesh?.dispose()
        shader.dispose()
    }
}
