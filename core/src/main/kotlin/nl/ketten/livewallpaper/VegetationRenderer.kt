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
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Draws the three vegetation layers into the intensity FBO (SDD §6.2).
 *
 * Generation runs once per scene (start, new day, HUD position, screen size; SDD §2) on a worker thread; the
 * meshes are uploaded on the GL thread at the next frame. Until then the previous vegetation stays. A failed
 * generation is logged and leaves only the PCB and the HUD (SDD §9). [draw] allocates nothing.
 */
class VegetationRenderer(private val generator: VegetationGenerator = VegetationGenerator()) : Disposable {
    private val shader = ShaderProgram(
        Gdx.files.internal("shaders/veg.vert"), Gdx.files.internal("shaders/veg.frag")
    ).also { if (!it.isCompiled) throw GdxRuntimeException("vegetation shader: " + it.log) }
    private val projection = Matrix4()
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ketten-vegetation").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    private var meshes: Array<Array<Mesh>> = Array(DepthModel.LAYER_DEPTHS.size) { emptyArray() }
    private var current: VegetationParams? = null

    /** Mosaic unit in art px: tiles of 2 units with a joint of 1, on every screen the same physical size. */
    private var mosaic = 1

    @Volatile private var requested: VegetationParams? = null
    @Volatile private var finished: Pair<VegetationParams, VegetationGeometry?>? = null
    private var job: Future<*>? = null

    /** Geometry on screen now, for the render checks. */
    var geometry: VegetationGeometry? = null
        private set

    /** Called on the worker thread when new vegetation is ready to upload. */
    var onReady: () -> Unit = {}

    fun request(p: VegetationParams) {
        if (p == requested) return
        requested = p
        job = executor.submit {
            if (requested != p) return@submit
            val t0 = System.nanoTime()
            val g = try {
                generator.generate(p)
            } catch (e: Throwable) {
                Gdx.app?.error(TAG, "vegetation generation failed; showing PCB and HUD only", e)
                null
            }
            if (requested != p) return@submit
            val ms = (System.nanoTime() - t0) / 1_000_000
            Gdx.app?.log(TAG, "vegetation ${p.artW}x${p.artH} ${p.hud} day ${p.dayKey}: ${g?.layers?.joinToString { it.vertexCount.toString() }} vertices in $ms ms")
            finished = p to g
            onReady()
        }
    }

    /** Blocks until the last request is generated (frame export and render tests). */
    fun await() {
        job?.get()
    }

    /** GL thread, once per frame: upload a finished generation. */
    fun uploadIfReady(artW: Int, artH: Int) {
        val f = finished ?: return
        finished = null
        if (f.first != requested) return
        projection.setToOrtho2D(0f, 0f, artW.toFloat(), artH.toFloat())
        mosaic = maxOf(1, Math.round(minOf(artW.toFloat(), artH * 0.5f) / 540f))
        disposeMeshes()
        val g = f.second
        geometry = g
        current = f.first
        if (g == null) return
        meshes = Array(g.layers.size) { li ->
            g.layers[li].chunks.map { c ->
                Mesh(
                    true, c.vertices.size / VegetationGenerator.FLOATS_PER_VERTEX, c.indices.size,
                    VertexAttribute(VertexAttributes.Usage.Position, 2, "a_anchor"),
                    VertexAttribute(VertexAttributes.Usage.Generic, 2, "a_target"),
                    VertexAttribute(VertexAttributes.Usage.Generic, 2, "a_offset"),
                    VertexAttribute(VertexAttributes.Usage.Generic, 2, "a_time"),
                    VertexAttribute(VertexAttributes.Usage.Generic, 1, "a_intensity"),
                    VertexAttribute(VertexAttributes.Usage.Generic, 1, "a_wind"),
                    VertexAttribute(VertexAttributes.Usage.Generic, 2, "a_grow"),
                    VertexAttribute(VertexAttributes.Usage.Generic, 1, "a_rim"),
                ).apply {
                    setVertices(c.vertices)
                    setIndices(c.indices)
                }
            }.toTypedArray()
        }
    }

    /**
     * Layer [layer] at visible growth [v], moved by [shiftX], [shiftY] whole art pixels. [leds]: the LED light
     * points in art px (x0, y0, x1, y1), [ledRadius] their reach, [ledsOn] whether they burn.
     */
    fun draw(layer: Int, v: Float, shiftX: Float, shiftY: Float, leds: FloatArray, ledRadius: Float, ledsOn: Boolean) {
        val list = meshes.getOrNull(layer) ?: return
        if (list.isEmpty()) return
        Gdx.gl.glDisable(GL20.GL_BLEND)
        shader.bind()
        shader.setUniformMatrix("u_projTrans", projection)
        shader.setUniformf("u_v", v)
        shader.setUniformf("u_base", GrowthClock.LAYER_BASE[layer])
        shader.setUniformf("u_ledGain", LED_GAIN[layer])
        shader.setUniformf("u_backlit", if (layer == DepthModel.NEAR) 1f else 0f)
        shader.setUniformf("u_shift", shiftX, shiftY)
        shader.setUniformf("u_shiftPx", shiftX, shiftY)
        shader.setUniformf("u_cell", 3f * mosaic)
        shader.setUniformf("u_gap", mosaic.toFloat())
        shader.setUniformf("u_led0", leds[0], leds[1])
        shader.setUniformf("u_led1", leds[2], leds[3])
        shader.setUniformf("u_ledR", ledRadius)
        shader.setUniformf("u_ledOn", if (ledsOn) 1f else 0f)
        for (m in list) m.render(shader, GL20.GL_TRIANGLES)
    }

    private fun disposeMeshes() {
        for (layer in meshes) for (m in layer) m.dispose()
        meshes = Array(DepthModel.LAYER_DEPTHS.size) { emptyArray() }
    }

    override fun dispose() {
        executor.shutdownNow()
        disposeMeshes()
        shader.dispose()
    }

    private companion object {
        const val TAG = "KETTEN"

        /** LED light per layer: background out of reach, middle lit from the front, near layer backlit. */
        val LED_GAIN = floatArrayOf(0f, 0f, 0f, 1f, 1f)
    }
}
