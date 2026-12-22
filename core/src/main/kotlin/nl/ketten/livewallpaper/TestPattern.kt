package nl.ketten.livewallpaper

import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.utils.Disposable

/**
 * Test figure for the pipeline (SDD §12, phase 2), drawn into the intensity FBO:
 * six solid bars at exactly k/5 (must come out undithered as palette index k) and a
 * ramp 0..1 (must dither only between neighbouring palette colours).
 */
class TestPattern : Disposable {
    private val batch = SpriteBatch()
    private val white: Texture

    init {
        val pm = Pixmap(1, 1, Pixmap.Format.RGBA8888).apply { setColor(1f, 1f, 1f, 1f); fill() }
        white = Texture(pm)
        pm.dispose()
    }

    fun draw(artW: Int, artH: Int) {
        batch.projectionMatrix.setToOrtho2D(0f, 0f, artW.toFloat(), artH.toFloat())
        batch.begin()
        val (barY0, barY1) = barRows(artH)
        for (k in 0..5) {
            val (x0, x1) = barColumns(artW, k)
            val t = Palette.tint(k)
            batch.setColor(t, t, t, 1f)
            batch.draw(white, x0.toFloat(), barY0.toFloat(), (x1 - x0).toFloat(), (barY1 - barY0).toFloat())
        }
        val (rampY0, rampY1) = rampRows(artH)
        for (x in 0 until artW) {
            val t = x / (artW - 1f)
            batch.setColor(t, t, t, 1f)
            batch.draw(white, x.toFloat(), rampY0.toFloat(), 1f, (rampY1 - rampY0).toFloat())
        }
        batch.setColor(1f, 1f, 1f, 1f)
        batch.end()
    }

    override fun dispose() {
        batch.dispose()
        white.dispose()
    }

    companion object {
        /** Rows [y0, y1) of the solid bars, in art pixels. */
        fun barRows(artH: Int) = Pair((0.80f * artH).toInt(), (0.86f * artH).toInt())

        /** Columns [x0, x1) of bar k, in art pixels. */
        fun barColumns(artW: Int, k: Int) = Pair(k * artW / 6, (k + 1) * artW / 6)

        /** Rows [y0, y1) of the ramp, in art pixels. */
        fun rampRows(artH: Int) = Pair((0.88f * artH).toInt(), (0.94f * artH).toInt())
    }
}
