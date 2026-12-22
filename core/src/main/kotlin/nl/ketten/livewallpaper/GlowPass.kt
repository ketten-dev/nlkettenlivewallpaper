package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.GdxRuntimeException

/**
 * The look of the original KETTEN artwork: the scene's intensities through a colour ramp (neon green, amber for
 * accents) plus glow. The glow is computed once per scene render, at a quarter and an eighth of the screen, so it
 * costs little; the output pass then only combines three textures.
 */
class GlowPass : Disposable {
    private val bright = load("glow_bright.frag")
    private val blur = load("glow_blur.frag")
    private val final = load("glow_final.frag")
    private val batch = SpriteBatch(1)
    private val ramp: Texture
    private var quarterA: FrameBuffer? = null
    private var quarterB: FrameBuffer? = null
    private var eighthA: FrameBuffer? = null
    private var eighthB: FrameBuffer? = null
    private var w = 0
    private var h = 0

    init {
        val pm = Pixmap(256, 2, Pixmap.Format.RGBA8888)
        for (x in 0 until 256) {
            val i = x / 255f
            pm.drawPixel(x, 0, rampColour(GREEN, i))
            pm.drawPixel(x, 1, rampColour(AMBER, i))
        }
        ramp = Texture(pm).apply { setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear) }
        pm.dispose()
    }

    fun resize(outW: Int, outH: Int) {
        if (outW == w && outH == h && quarterA != null) return
        w = outW
        h = outH
        listOf(quarterA, quarterB, eighthA, eighthB).forEach { it?.dispose() }
        fun fb(div: Int) = FrameBuffer(Pixmap.Format.RGBA8888, maxOf(1, outW / div), maxOf(1, outH / div), false).also {
            it.colorBufferTexture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        }
        quarterA = fb(4); quarterB = fb(4); eighthA = fb(8); eighthB = fb(8)
    }

    /** Glow of [scene]; top level only (not inside another framebuffer). */
    fun computeGlow(scene: Texture) {
        val qa = quarterA ?: return
        val qb = quarterB!!
        val ea = eighthA!!
        val eb = eighthB!!
        pass(qa, bright, scene) { it.setUniformi("u_ramp", 1) }
        repeat(2) {
            pass(qb, blur, qa.colorBufferTexture) { it.setUniformf("u_dir", 1.5f / qa.width, 0f) }
            pass(qa, blur, qb.colorBufferTexture) { it.setUniformf("u_dir", 0f, 1.5f / qa.height) }
        }
        pass(ea, blur, qa.colorBufferTexture) { it.setUniformf("u_dir", 0f, 0f) }
        repeat(2) {
            pass(eb, blur, ea.colorBufferTexture) { it.setUniformf("u_dir", 2f / ea.width, 0f) }
            pass(ea, blur, eb.colorBufferTexture) { it.setUniformf("u_dir", 0f, 2f / ea.height) }
        }
    }

    /** Output into whatever framebuffer is bound now, of [outW]×[outH] pixels. */
    fun draw(scene: Texture, outW: Int, outH: Int) {
        Gdx.gl.glViewport(0, 0, outW, outH)
        quarterA?.colorBufferTexture?.bind(2)
        eighthA?.colorBufferTexture?.bind(3)
        ramp.bind(1)
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
        batch.shader = final
        batch.projectionMatrix.setToOrtho2D(0f, 0f, outW.toFloat(), outH.toFloat())
        batch.disableBlending()
        batch.begin()
        final.setUniformi("u_ramp", 1)
        final.setUniformi("u_glow", 2)
        final.setUniformi("u_wide", 3)
        final.setUniformf("u_target", outW.toFloat(), outH.toFloat())
        final.setUniformf("u_glowNear", GLOW_NEAR)
        final.setUniformf("u_glowWide", GLOW_WIDE)
        batch.draw(scene, 0f, 0f, outW.toFloat(), outH.toFloat())
        batch.end()
    }

    private fun pass(target: FrameBuffer, shader: ShaderProgram, source: Texture, setup: (ShaderProgram) -> Unit) {
        target.begin()
        ramp.bind(1)
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
        batch.shader = shader
        batch.projectionMatrix.setToOrtho2D(0f, 0f, target.width.toFloat(), target.height.toFloat())
        batch.disableBlending()
        batch.begin()
        shader.setUniformf("u_target", target.width.toFloat(), target.height.toFloat())
        setup(shader)
        batch.draw(source, 0f, 0f, target.width.toFloat(), target.height.toFloat())
        batch.end()
        target.end()
    }

    override fun dispose() {
        listOf(quarterA, quarterB, eighthA, eighthB).forEach { it?.dispose() }
        batch.dispose()
        bright.dispose(); blur.dispose(); final.dispose()
        ramp.dispose()
    }

    companion object {
        /** Glow strength near (quarter) and wide (eighth). */
        const val GLOW_NEAR = 0.6f
        const val GLOW_WIDE = 0.45f

        /** Colour ramp of the green scene, intensity → RGB, after the original artwork. */
        val GREEN = arrayOf(
            0.00f to 0x000000, 0.08f to 0x010804, 0.20f to 0x031B0C, 0.35f to 0x063A1B, 0.55f to 0x0C6631,
            0.75f to 0x188F48, 0.90f to 0x3EC274, 1.00f to 0xA6EDC2,
        )

        /** Amber accents. */
        val AMBER = arrayOf(0.00f to 0x000000, 0.33f to 0x4A2800, 0.67f to 0xE08A10, 1.00f to 0xFFDA7A)

        fun rampColour(stops: Array<Pair<Float, Int>>, i: Float): Int {
            var k = 0
            while (k < stops.size - 2 && i > stops[k + 1].first) k++
            val (a, ca) = stops[k]
            val (b, cb) = stops[k + 1]
            val f = ((i - a) / (b - a)).coerceIn(0f, 1f)
            fun ch(c: Int, s: Int) = (c shr s) and 255
            fun mix(s: Int) = Math.round(ch(ca, s) + (ch(cb, s) - ch(ca, s)) * f)
            return (mix(16) shl 24) or (mix(8) shl 16) or (mix(0) shl 8) or 255
        }

        private fun load(frag: String) = ShaderProgram(Gdx.files.internal("shaders/post.vert"), Gdx.files.internal("shaders/$frag"))
            .also { if (!it.isCompiled) throw GdxRuntimeException("$frag: " + it.log) }
    }
}
