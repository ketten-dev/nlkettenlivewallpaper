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

    /** Drawn parts of the plants (route 1 of the look): leaves, fern, bud, trunk and stem textures. */
    val atlas = Texture(Gdx.files.internal("veg/atlas.png"), true).apply {
        setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear)
        setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge)
    }
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ketten-vegetation").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    private var meshes: Array<Array<Mesh>> = Array(DepthModel.LAYER_DEPTHS.size) { emptyArray() }
    private var current: VegetationParams? = null

    /** Light of the scene (phase 5): daylight of the time mode (SDD §6.6) and the season factor (§6.4). */
    var daylight = 1f
    var seasonLight = 1f

    /** The HUD's shadow: rectangles x0 y0 x1 y1 in screen px (HudRenderer.shadowRects) and how many are valid. */
    var shadowRects = FloatArray(4)
    var shadowCount = 0

    /** Scale of the art grid, k = min(w, h/2) / 540. */
    private var viewK = 1f

    /** Wind (SDD §6.3): running time in seconds and whether it blows. */
    var windTime = 0.0
    var windOn = false

    /** Screen pixels per art pixel, set by the pipeline before the upload. */
    var scaleOverride = 1f
    private var scale = 1f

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
        viewK = minOf(artW.toFloat(), 0.5f * artH) / 540f
        // Screen pixels per art pixel: the scene FBO has the screen size.
        scale = scaleOverride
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
                    VertexAttribute(VertexAttributes.Usage.Generic, 3, "a_local"),
                    VertexAttribute(VertexAttributes.Usage.Generic, 2, "a_uv"),
                    VertexAttribute(VertexAttributes.Usage.Generic, 4, "a_region"),
                    VertexAttribute(VertexAttributes.Usage.Generic, 1, "a_emit"),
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
        atlas.bind(0)
        shader.bind()
        shader.setUniformi("u_atlas", 0)
        shader.setUniformMatrix("u_projTrans", projection)
        shader.setUniformf("u_v", v)
        shader.setUniformf("u_base", GrowthClock.LAYER_BASE[layer])
        shader.setUniformf("u_ledGain", LED_GAIN[layer])
        shader.setUniformf("u_ambient", AMBIENT[layer] * daylight * seasonLight)
        shader.setUniformf("u_emitLight", 0.75f + 0.25f * daylight)
        val phase = (windTime * WIND_OMEGA[layer] + 1.3 * layer) % (2.0 * Math.PI)
        val gust = 0.7f + 0.3f * kotlin.math.sin((windTime * 0.31 + layer).toFloat())
        shader.setUniformf("u_windPhase", phase.toFloat())
        shader.setUniformf("u_windAmp", if (windOn) VegetationGenerator.WIND_BASE * VegetationGenerator.WIND_FACTOR[layer] * gust else 0f)
        shader.setUniformf("u_shift", shiftX, shiftY)
        shader.setUniformf("u_scale", scale)
        shader.setUniformf("u_sparkle", if (layer >= DepthModel.MIDDLE) 1f else 0f)
        shader.setUniformf("u_led0", leds[0], leds[1])
        shader.setUniformf("u_led1", leds[2], leds[3])
        shader.setUniformf("u_ledR", ledRadius * LED_REACH)
        shader.setUniformf("u_ledOn", if (ledsOn) 1f else 0f)
        shader.setUniform4fv("u_shadow", shadowRects, 0, shadowRects.size)
        shader.setUniformf("u_shadowN", shadowCount.toFloat())
        shader.setUniformf("u_shadowFeather", SHADOW_FEATHER * viewK * scale)
        shader.setUniformf("u_shadowDim", SHADOW_DIM)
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
        atlas.dispose()
    }

    private companion object {
        const val TAG = "KETTEN"

        /**
         * Light model (phase 5): share of the ambient light per layer, and how strongly the LEDs light it. The far
         * layers live on ambient light alone; the front ones get much of their light from the LEDs, so they go dark
         * when the LEDs are off.
         */
        val AMBIENT = floatArrayOf(1f, 1f, 1f, 0.75f, 0.55f)
        val LED_GAIN = floatArrayOf(0f, 0f, 0.15f, 0.7f, 1.1f)

        /** Shadow of the HUD: plants keep this share of their light behind the text; soft edge in art px at k = 1. */
        const val SHADOW_DIM = 0.14f
        const val SHADOW_FEATHER = 10f

        /** R of the LED falloff 1 / (1 + (d / R)²) relative to the pipeline's light radius. */
        const val LED_REACH = 1.6f

        /** Wind ω per layer (rad/s): slow in the depth, quicker up front. */
        val WIND_OMEGA = doubleArrayOf(1.2, 1.3, 1.45, 1.75, 2.0)
    }
}
