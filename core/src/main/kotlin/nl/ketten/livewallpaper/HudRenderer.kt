package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.utils.Disposable
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * HUD block (SDD §4.4, §5.3): chain-link logo, KETTEN, subtitle, time, date, battery.
 *
 * Phase 1 draws straight to the screen in palette colours. From phase 2 on this moves into the
 * intensity FBO and the palette pass colours it (SDD §4.2).
 * Layouts are rebuilt only when a text or the screen size changes; [draw] allocates nothing.
 */
class HudRenderer : Disposable {
    private val batch = SpriteBatch()
    private var logo: Texture? = null
    private var fontLarge: BitmapFont? = null
    private var fontMedium: BitmapFont? = null
    private var fontSmall: BitmapFont? = null

    private val wordmark = Line()
    private val subtitle = Line()
    private val time = Line()
    private val date = Line()
    private val battery = Line()

    private var width = 0
    private var height = 0
    private var logoX = 0f
    private var logoY = 0f
    private var logoW = 0f
    private var logoH = 0f

    private var timeText = ""
    private var dateText = ""
    private var batteryText = ""

    fun create() {
        logo = loadLogo()
    }

    fun resize(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        width = w
        height = h
        batch.projectionMatrix.setToOrtho2D(0f, 0f, w.toFloat(), h.toFloat())
        createFonts(h)
        layout()
    }

    fun setTexts(time: String, date: String, battery: String) {
        if (time == timeText && date == dateText && battery == batteryText) return
        timeText = time
        dateText = date
        batteryText = battery
        layout()
    }

    fun draw() {
        if (width == 0) return
        batch.begin()
        logo?.let { batch.draw(it, logoX, logoY, logoW, logoH) }
        wordmark.draw(batch)
        subtitle.draw(batch)
        time.draw(batch)
        date.draw(batch)
        battery.draw(batch)
        batch.end()
    }

    private fun layout() {
        if (width == 0) return
        val h = height.toFloat()
        val center = HUD_CENTER_LOW * h

        logo?.let {
            val m = max(1, (0.045f * h / it.height).roundToInt())
            logoW = (it.width * m).toFloat()
            logoH = (it.height * m).toFloat()
            logoX = ((width - logoW) / 2f).roundToInt().toFloat()
            logoY = (center + 0.100f * h - logoH / 2f).roundToInt().toFloat()
        }
        wordmark.set(fontMedium, "KETTEN", TINT_4, center + 0.062f * h)
        subtitle.set(fontSmall, SUBTITLE, TINT_3, center + 0.037f * h)
        time.set(fontLarge, timeText, TINT_4, center - 0.005f * h)
        date.set(fontSmall, dateText, TINT_3, center - 0.045f * h)
        battery.set(fontSmall, batteryText, TINT_4, center - 0.080f * h)
    }

    /** Silkscreen is drawn on an 8-unit grid: sizes that are a multiple of 8 stay pixel-sharp. */
    private fun createFonts(h: Int) {
        disposeFonts()
        val u = max(1, (h / 600f).roundToInt())
        try {
            val generator = FreeTypeFontGenerator(Gdx.files.internal(FONT_FILE))
            try {
                fontSmall = generate(generator, 8 * u)
                fontMedium = generate(generator, 16 * u)
                fontLarge = generate(generator, 24 * u)
            } finally {
                generator.dispose()
            }
        } catch (e: Exception) {
            // SDD §9: missing or broken font -> log and fall back to LibGDX's built-in font, never crash.
            Gdx.app.error(TAG, "Font $FONT_FILE unusable, falling back to the default font", e)
            disposeFonts()
            fontSmall = fallbackFont(u.toFloat())
            fontMedium = fallbackFont(2f * u)
            fontLarge = fallbackFont(3f * u)
        }
    }

    private fun generate(generator: FreeTypeFontGenerator, size: Int): BitmapFont {
        val p = FreeTypeFontGenerator.FreeTypeFontParameter().apply {
            this.size = size
            mono = true
            color = Color.WHITE
            minFilter = Texture.TextureFilter.Nearest
            magFilter = Texture.TextureFilter.Nearest
            characters = FreeTypeFontGenerator.DEFAULT_CHARS + "—"
        }
        return generator.generateFont(p).apply { setUseIntegerPositions(true) }
    }

    private fun fallbackFont(scale: Float) = BitmapFont().apply {
        data.setScale(scale)
        setUseIntegerPositions(true)
        region.texture.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest)
    }

    /**
     * logo_ketten_mark.png is an intensity map: value / 255 = intensity, 0 = nothing (SDD §4.4).
     * Until the palette pass exists (phase 2) the intensities are mapped to palette colours here.
     */
    private fun loadLogo(): Texture? = try {
        val src = Pixmap(Gdx.files.internal(LOGO_FILE))
        val out = Pixmap(src.width, src.height, Pixmap.Format.RGBA8888)
        val singleChannel = src.format == Pixmap.Format.Alpha || src.format == Pixmap.Format.Intensity
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                val px = src.getPixel(x, y)
                val v = if (singleChannel) px and 0xFF else (px ushr 24) and 0xFF
                val index = (v / 51f).roundToInt().coerceIn(0, 5)
                if (index > 0) out.drawPixel(x, y, PALETTE_RGBA[index])
            }
        }
        src.dispose()
        Texture(out).also {
            it.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest)
            out.dispose()
        }
    } catch (e: Exception) {
        Gdx.app.error(TAG, "Logo $LOGO_FILE unusable, showing only the word KETTEN", e)
        null
    }

    private fun disposeFonts() {
        fontSmall?.dispose(); fontSmall = null
        fontMedium?.dispose(); fontMedium = null
        fontLarge?.dispose(); fontLarge = null
    }

    override fun dispose() {
        disposeFonts()
        logo?.dispose()
        batch.dispose()
    }

    /** One centred line of text with its layout cached. */
    private inner class Line {
        private val layout = GlyphLayout()
        private var font: BitmapFont? = null
        private var x = 0f
        private var y = 0f

        fun set(f: BitmapFont?, text: String, tint: Color, centerY: Float) {
            font = f
            if (f == null) return
            layout.setText(f, text, tint, 0f, com.badlogic.gdx.utils.Align.left, false)
            x = ((width - layout.width) / 2f).roundToInt().toFloat()
            y = (centerY + layout.height / 2f).roundToInt().toFloat()
        }

        fun draw(b: SpriteBatch) {
            font?.draw(b, layout, x, y)
        }
    }

    companion object {
        private const val TAG = "KETTEN"
        private const val FONT_FILE = "fonts/Silkscreen-Regular.ttf"
        private const val LOGO_FILE = "logo_ketten_mark.png"
        private const val SUBTITLE = "— ORGANIC // HARDWARE —"

        /** HUD position LOW (default, SDD §5.3). Positions MIDDLE and HIGH arrive with the settings in phase 6. */
        private const val HUD_CENTER_LOW = 0.36f

        /** SDD §4.1, as RGBA8888. */
        private val PALETTE_RGBA = intArrayOf(
            0x000000FF, 0x143326FF, 0x2B5843FF, 0x589376FF, 0xA7CFAFFF.toInt(), 0xE6F4E9FF.toInt()
        )
        private val TINT_3 = Color(PALETTE_RGBA[3])
        private val TINT_4 = Color(PALETTE_RGBA[4])
    }
}
