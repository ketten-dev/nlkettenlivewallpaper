package nl.ketten.livewallpaper

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Disposable
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * HUD block (SDD §4.4, §5.3): chain-link logo, KETTEN, subtitle, time, date, battery.
 *
 * Draws intensities into the intensity FBO, in art pixels; the palette pass turns them into colour.
 * Text uses exact tints (k/5), so it comes out solid, without dither.
 * Layouts are rebuilt only when a text, the position or the FBO size changes; [draw] allocates nothing.
 */
class HudRenderer : Disposable {
    private val batch = SpriteBatch()
    private var logo: Texture? = null
    private var logoSmall: Texture? = null
    private var activeLogo: Texture? = null
    private var fontLarge: BitmapFont? = null
    private var fontMedium: BitmapFont? = null
    private var fontSmall: BitmapFont? = null
    private var fontUnit = 0

    private val wordmark = Line()
    private val subtitle = Line()
    private val time = Line()
    private val date = Line()
    private val battery = Line()
    private val contact = Line()
    private val previewLabel = Line()

    private var width = 0
    private var height = 0
    private var position = HudPosition.LOW
    private var logoX = 0f
    private var logoY = 0f
    private var logoW = 0f
    private var logoH = 0f

    private var timeText = ""
    private var dateText = ""
    private var batteryText = ""
    private var contactText = ""
    private var preview = false

    fun create() {
        logo = loadLogo(LOGO_FILE)
        logoSmall = loadLogo(LOGO_SMALL_FILE)
    }

    /** [artW]×[artH] is the size of the intensity FBO. */
    fun resize(artW: Int, artH: Int) {
        if (artW <= 0 || artH <= 0) return
        if (artW == width && artH == height) return
        width = artW
        height = artH
        batch.projectionMatrix.setToOrtho2D(0f, 0f, artW.toFloat(), artH.toFloat())
        val u = max(1, (artH / 600f).roundToInt())
        if (u != fontUnit) createFonts(u)
        layout()
    }

    fun setPosition(p: HudPosition) {
        if (p == position) return
        position = p
        layout()
    }

    /**
     * Texts of the block. Empty texts are not drawn, but every line keeps its place (the lock screen hides the clock
     * without the layout jumping, SDD §5.4). [preview]: the small `PREVIEW` label while overrides are set (REQ-23).
     */
    fun setTexts(time: String, date: String, battery: String, contact: String = "", preview: Boolean = false) {
        if (time == timeText && date == dateText && battery == batteryText && contact == contactText && preview == this.preview) return
        timeText = time
        dateText = date
        batteryText = battery
        contactText = contact
        this.preview = preview
        layout()
    }

    fun draw() {
        if (width == 0) return
        batch.begin()
        batch.setColor(1f, 1f, 1f, 1f)
        activeLogo?.let { batch.draw(it, logoX, logoY, logoW, logoH) }
        wordmark.draw(batch)
        subtitle.draw(batch)
        time.draw(batch)
        date.draw(batch)
        battery.draw(batch)
        contact.draw(batch)
        previewLabel.draw(batch)
        batch.end()
    }

    private fun layout() {
        if (width == 0) return
        val h = height.toFloat()
        val center = position.center * h

        // The largest mark that fits between the top of the block and the word KETTEN:
        // the full mark at an integer scale, or the half-size mark on coarse art grids (SDD §4.4).
        val maxH = LOGO_MAX_HEIGHT * h
        val big = logo
        val small = logoSmall
        activeLogo = when {
            big != null && big.height <= maxH -> big
            small != null -> small
            else -> big
        }
        activeLogo?.let {
            val m = max(1, (maxH / it.height).toInt())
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
        contact.set(fontSmall, contactText.uppercase(), TINT_3, center - 0.104f * h)
        previewLabel.set(fontSmall, if (preview) PREVIEW else "", TINT_3, center - 0.123f * h)
    }

    /** Silkscreen is drawn on an 8-unit grid: sizes that are a multiple of 8 stay pixel-sharp. */
    private fun createFonts(u: Int) {
        disposeFonts()
        fontUnit = u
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
     * Loaded as grey (v, v, v) with alpha 0 where v = 0, so it is drawn into the FBO unchanged.
     */
    private fun loadLogo(file: String): Texture? = try {
        val src = Pixmap(Gdx.files.internal(file))
        val out = Pixmap(src.width, src.height, Pixmap.Format.RGBA8888)
        val singleChannel = src.format == Pixmap.Format.Alpha || src.format == Pixmap.Format.Intensity
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                val px = src.getPixel(x, y)
                val v = if (singleChannel) px and 0xFF else (px ushr 24) and 0xFF
                if (v > 0) out.drawPixel(x, y, (v shl 24) or (v shl 16) or (v shl 8) or 0xFF)
            }
        }
        src.dispose()
        Texture(out).also {
            it.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest)
            out.dispose()
        }
    } catch (e: Exception) {
        Gdx.app.error(TAG, "Logo $file unusable", e)
        null
    }

    private fun disposeFonts() {
        fontSmall?.dispose(); fontSmall = null
        fontMedium?.dispose(); fontMedium = null
        fontLarge?.dispose(); fontLarge = null
        fontUnit = 0
    }

    override fun dispose() {
        disposeFonts()
        logo?.dispose()
        logoSmall?.dispose()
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
            layout.setText(f, text, tint, 0f, Align.left, false)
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
        private const val LOGO_SMALL_FILE = "logo_ketten_mark_small.png"

        /** Logo height limit as a fraction of the screen height: keeps it inside the block and clear of KETTEN. */
        private const val LOGO_MAX_HEIGHT = 0.054f
        private const val SUBTITLE = "— ORGANIC // HARDWARE —"
        private const val PREVIEW = "PREVIEW"

        private val TINT_3 = Color(Palette.tint(3), Palette.tint(3), Palette.tint(3), 1f)
        private val TINT_4 = Color(Palette.tint(4), Palette.tint(4), Palette.tint(4), 1f)
    }
}
