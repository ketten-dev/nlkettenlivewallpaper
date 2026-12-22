package nl.ketten.livewallpaper.android

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import nl.ketten.livewallpaper.AmberHangers
import nl.ketten.livewallpaper.HudFormat
import nl.ketten.livewallpaper.Biome
import nl.ketten.livewallpaper.HudPosition
import nl.ketten.livewallpaper.PlantStyle
import nl.ketten.livewallpaper.R
import nl.ketten.livewallpaper.Season
import nl.ketten.livewallpaper.WEBSITE_URL
import nl.ketten.livewallpaper.WallpaperSettings
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

/**
 * Launcher activity and the wallpaper's settings (SDD §3.3, §3.5). Every change is written to SharedPreferences at
 * once; the wallpaper picks it up through its listener. Weather follows in phase 9.
 * Built in code: a sheet ([SettingsSheet]) over the live wallpaper with a plain list of rows in the colours of the
 * wallpaper, no support libraries.
 */
class SettingsActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var previewTimeButton: Button
    private lateinit var previewDateButton: Button
    private lateinit var backToLive: Button

    private lateinit var sheet: SettingsSheet
    private var wasActive = false

    /**
     * The window shows the wallpaper itself (theme KettenSettingsTheme, windowShowWallpaper): the settings are a sheet
     * over the live scene (owner, 18-12-2026), so every change is visible at once without "Set as wallpaper".
     */
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), dp(32))
        }
        val scroll = ScrollView(this).apply {
            addView(list, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        sheet = SettingsSheet(this, sheetHeader(), scroll).apply {
            background = GradientDrawable().apply {
                setColor(SHEET)
                val r = dp(22).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(dp(1), DARK)
            }
            clipToOutline = true
        }
        val root = FrameLayout(this)
        root.addView(sheet, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.BOTTOM))
        setContentView(root)
        sheet.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (resumed) shareSheetTop() }
        root.setOnApplyWindowInsetsListener { _, insets ->
            root.post { sheet.setSpace(root.height - insets.systemWindowInsetTop - dp(8), insets.systemWindowInsetBottom) }
            insets
        }
        root.addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) v.requestApplyInsets()
        }
        build(Settings.read(this))
        // Showing KETTEN already: open on the scene with only the header; otherwise full, with the button to set it.
        wasActive = wallpaperActive()
        sheet.snapTo(if (wasActive) SettingsSheet.Stop.PEEK else SettingsSheet.Stop.FULL, animate = false)
    }

    private var resumed = false

    /** The wallpaper behind this window gets the same touches; it must ignore those on the sheet. */
    private fun shareSheetTop() {
        val at = IntArray(2)
        sheet.getLocationOnScreen(at)
        KettenLiveWallpaperService.sheetTop = at[1].toFloat()
    }

    override fun onPause() {
        resumed = false
        KettenLiveWallpaperService.sheetTop = Float.MAX_VALUE
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        shareSheetTop()
        updatePreviewRows(Settings.read(this))
        // Just set as wallpaper in the picker: show it.
        val active = wallpaperActive()
        if (active && !wasActive) sheet.snapTo(SettingsSheet.Stop.PEEK)
        wasActive = active
    }

    private fun wallpaperActive() = runCatching {
        WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName
    }.getOrDefault(false)

    /** Handle, name and hint: what shows when the sheet is down. */
    private fun sheetHeader() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(10), dp(24), dp(14))
        addView(View(this@SettingsActivity).apply {
            background = GradientDrawable().apply { setColor(DIM); cornerRadius = dp(3).toFloat() }
        }, LinearLayout.LayoutParams(dp(44), dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(10) })
        addView(text(getString(R.string.app_name), 26f, LIGHT).apply {
            gravity = Gravity.CENTER
            runCatching { typeface = Typeface.createFromAsset(assets, "fonts/VT323-Regular.ttf") }
        })
        addView(text(getString(R.string.sheet_hint), 13f, MID).apply { gravity = Gravity.CENTER })
    }

    private fun build(s: WallpaperSettings) {
        // Header
        list.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher_foreground)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(112), dp(112)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        list.addView(text(getString(R.string.settings_intro), 15f, MID).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
        list.addView(button(getString(R.string.set_wallpaper)) { openWallpaperPicker() }, centered(dp(20)))

        // Scene
        header(R.string.section_scene)
        choice(
            R.string.biome, listOf(Biome.LOW_VEGETATION, Biome.DECIDUOUS_FOREST, Biome.PINE_FOREST, Biome.JUNGLE, Biome.MICRO_BIOLOGY), s.biome,
            { getString(when (it) {
                Biome.LOW_VEGETATION -> R.string.biome_low
                Biome.DECIDUOUS_FOREST -> R.string.biome_deciduous
                Biome.PINE_FOREST -> R.string.biome_pine
                Biome.JUNGLE -> R.string.biome_jungle
                Biome.MICRO_BIOLOGY -> R.string.biome_micro
            }) }
        ) { v -> Settings.edit(this) { putString(Settings.BIOME, v.name) } }
        choice(
            R.string.plant_style, PlantStyle.values().toList(), s.plantStyle,
            { getString(when (it) { PlantStyle.FLOWING -> R.string.plant_style_flowing; PlantStyle.PIXEL -> R.string.plant_style_pixel }) }
        ) { v -> Settings.edit(this) { putString(Settings.PLANT_STYLE, v.name) } }
        switch(R.string.wind, s.windEnabled) { v -> Settings.edit(this) { putBoolean(Settings.WIND, v) } }
        switch(R.string.particles, s.particlesEnabled) { v -> Settings.edit(this) { putBoolean(Settings.PARTICLES, v) } }
        switch(R.string.touch_leds, s.touchLeds) { v ->
            // Off: all burn, otherwise a lamp that was tapped out could not be lit again.
            Settings.edit(this) { putBoolean(Settings.TOUCH_LEDS, v); if (!v) putInt(Settings.LEDS_OUT, 0) }
        }
        switch(R.string.touch_ring, s.touchRing) { v -> Settings.edit(this) { putBoolean(Settings.TOUCH_RING, v) } }
        choice(
            R.string.amber_title, AmberHangers.values().toList(), s.amberHangers,
            { getString(when (it) { AmberHangers.OFF -> R.string.amber_off; AmberHangers.FEW -> R.string.amber_few; AmberHangers.MANY -> R.string.amber_many }) }
        ) { v -> Settings.edit(this) { putString(Settings.AMBER, v.name) } }
        choice(
            R.string.season, listOf<Season?>(null) + Season.values(), s.seasonMode, { seasonName(it) }
        ) { v -> Settings.edit(this) { if (v == null) remove(Settings.SEASON) else putString(Settings.SEASON, v.name) } }
        slider(R.string.night_dim, (s.nightDim * 100).roundToInt(), 70) { v -> Settings.edit(this) { putFloat(Settings.NIGHT_DIM, v / 100f) } }
        gyroSwitch(s.gyroEnabled)

        // Clock
        header(R.string.section_clock)
        switch(R.string.hud_enabled, s.hudEnabled) { v -> Settings.edit(this) { putBoolean(Settings.HUD_ENABLED, v) } }
        choice(
            // Top to bottom as on the screen (owner, 18-12-2026).
            R.string.hud_position, listOf(HudPosition.HIGH, HudPosition.MIDDLE, HudPosition.LOW), s.hudPosition,
            { getString(when (it) { HudPosition.LOW -> R.string.position_low; HudPosition.MIDDLE -> R.string.position_middle; HudPosition.HIGH -> R.string.position_high }) }
        ) { v -> Settings.edit(this) { putString(Settings.HUD_POSITION, v.name) } }
        switch(R.string.hud_on_lockscreen, s.hudOnLockscreen) { v -> Settings.edit(this) { putBoolean(Settings.HUD_ON_LOCKSCREEN, v) } }
        list.addView(text(getString(R.string.contact_text), 15f, LIGHT).apply { setPadding(0, dp(14), 0, 0) })
        list.addView(EditText(this).apply {
            setText(s.contactText)
            hint = getString(R.string.contact_hint)
            setHintTextColor(DIM)
            setTextColor(WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(MID)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            filters = arrayOf(InputFilter.LengthFilter(WallpaperSettings.CONTACT_MAX))
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable?) {
                    Settings.edit(this@SettingsActivity) { putString(Settings.CONTACT, e?.toString()?.trim() ?: "") }
                }
            })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        // Display
        header(R.string.section_display)
        choice(
            R.string.pixel_size, listOf<Int?>(null, 1, 2, 3, 4), s.pixelSize, { it?.toString() ?: getString(R.string.auto) }
        ) { v -> Settings.edit(this) { if (v == null) remove(Settings.PIXEL_SIZE) else putInt(Settings.PIXEL_SIZE, v) } }
        choice(
            R.string.max_fps, WallpaperSettings.FPS_CHOICES.toList(), s.maxFps, { getString(R.string.fps_value, it) }
        ) { v -> Settings.edit(this) { putInt(Settings.MAX_FPS, v) } }

        // Preview (SDD §3.3: overrides with a PREVIEW label and "Back to live")
        header(R.string.section_preview)
        list.addView(text(getString(R.string.preview_intro), 13f, MID))
        previewTimeButton = row(R.string.preview_time) { pickTime() }
        previewDateButton = row(R.string.preview_date) { pickDate() }
        backToLive = button(getString(R.string.back_to_live)) {
            Settings.backToLive(this)
            updatePreviewRows(Settings.read(this))
        }
        list.addView(backToLive, centered(dp(12)))
        updatePreviewRows(s)

        // About KETTEN (SDD §3.5)
        header(R.string.section_about)
        list.addView(text(getString(R.string.about_text), 15f, MID))
        list.addView(button(getString(R.string.visit_website)) { openWebsite() }, centered(dp(16)))
        list.addView(text(getString(R.string.version_label, versionName()), 12f, DIM).apply { setPadding(0, dp(20), 0, 0) })
        list.addView(text(getString(R.string.credit_font), 12f, DIM).apply { setPadding(0, dp(4), 0, 0) })
    }

    // ---- Preview ----

    private fun updatePreviewRows(s: WallpaperSettings) {
        if (!::previewTimeButton.isInitialized) return
        previewTimeButton.text = s.previewTime?.let { HudFormat.time(LocalTime.of(it / 60, it % 60)) } ?: getString(R.string.live)
        previewDateButton.text = s.previewDate?.let {
            HudFormat.date(LocalDate.ofYearDay(LocalDate.now().year, it.coerceAtMost(LocalDate.now().lengthOfYear())), resources.configuration.locales[0].language)
        } ?: getString(R.string.live)
        backToLive.visibility = if (s.previewActive) View.VISIBLE else View.GONE
    }

    private fun pickTime() {
        val current = Settings.read(this).previewTime ?: LocalTime.now().let { it.hour * 60 + it.minute }
        TimePickerDialog(this, { _, h, m ->
            Settings.edit(this) { putInt(Settings.PREVIEW_TIME, h * 60 + m) }
            updatePreviewRows(Settings.read(this))
        }, current / 60, current % 60, true).show()
    }

    private fun pickDate() {
        val today = LocalDate.now()
        val current = Settings.read(this).previewDate?.let { LocalDate.ofYearDay(today.year, it.coerceAtMost(today.lengthOfYear())) } ?: today
        DatePickerDialog(this, { _, y, m, d ->
            Settings.edit(this) { putInt(Settings.PREVIEW_DATE, LocalDate.of(y, m + 1, d).dayOfYear) }
            updatePreviewRows(Settings.read(this))
        }, current.year, current.monthValue - 1, current.dayOfMonth).show()
    }

    private fun seasonName(s: Season?) = getString(
        when (s) {
            null -> R.string.auto
            Season.SPRING -> R.string.spring
            Season.SUMMER -> R.string.summer
            Season.AUTUMN -> R.string.autumn
            Season.WINTER -> R.string.winter
        }
    )

    // ---- Rows ----

    private fun header(title: Int) {
        list.addView(text(getString(title).uppercase(), 13f, MID).apply {
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.12f
            setPadding(0, dp(32), 0, dp(4))
        })
        list.addView(View(this).apply { setBackgroundColor(DARK) }, LinearLayout.LayoutParams(MATCH_PARENT, dp(1)))
    }

    private fun switch(title: Int, value: Boolean, onChange: (Boolean) -> Unit) {
        list.addView(Switch(this).apply {
            text = getString(title)
            textSize = 15f
            setTextColor(LIGHT)
            isChecked = value
            thumbTintList = android.content.res.ColorStateList.valueOf(LIGHT)
            trackTintList = android.content.res.ColorStateList.valueOf(MID)
            setPadding(0, dp(12), 0, dp(12))
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /**
     * Gyro perspective (SDD §3.3, REQ-14): opt-in, with the battery warning before it goes on; without a rotation
     * sensor the switch is off and disabled, with "Not available on this device".
     */
    private fun gyroSwitch(value: Boolean) {
        val available = GyroController(this).available
        val sw = Switch(this).apply {
            text = getString(if (available) R.string.gyro else R.string.gyro_unavailable)
            textSize = 15f
            setTextColor(if (available) LIGHT else DIM)
            isChecked = value && available
            isEnabled = available
            thumbTintList = android.content.res.ColorStateList.valueOf(LIGHT)
            trackTintList = android.content.res.ColorStateList.valueOf(MID)
            setPadding(0, dp(12), 0, dp(12))
        }
        sw.setOnCheckedChangeListener { b, on ->
            if (!on) {
                Settings.edit(this) { putBoolean(Settings.GYRO, false) }
                return@setOnCheckedChangeListener
            }
            AlertDialog.Builder(this)
                .setTitle(R.string.gyro)
                .setMessage(R.string.gyro_warning)
                .setPositiveButton(R.string.gyro_turn_on) { _, _ -> Settings.edit(this) { putBoolean(Settings.GYRO, true) } }
                .setNegativeButton(android.R.string.cancel) { _, _ -> b.isChecked = false }
                .setOnCancelListener { b.isChecked = false }
                .show()
        }
        list.addView(sw, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** A row with the title left and the current value right; tapping opens a list to choose from. */
    private fun <T> choice(title: Int, options: List<T>, value: T, label: (T) -> String, onChange: (T) -> Unit) {
        var current = value
        lateinit var b: Button
        b = row(title) {
            AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(options.map(label).toTypedArray(), options.indexOf(current)) { d, i ->
                    current = options[i]
                    b.text = label(current)
                    onChange(current)
                    d.dismiss()
                }
                .show()
        }
        b.text = label(value)
    }

    private fun row(title: Int, onClick: () -> Unit): Button {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        line.addView(text(getString(title), 15f, LIGHT), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val b = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            setTextColor(WHITE)
            isAllCaps = false
            textSize = 15f
            setOnClickListener { onClick() }
        }
        line.addView(b, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        list.addView(line, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return b
    }

    private fun slider(title: Int, value: Int, max: Int, onChange: (Int) -> Unit) {
        val label = text("", 15f, LIGHT).apply { setPadding(0, dp(14), 0, 0) }
        fun show(v: Int) { label.text = getString(R.string.percent_row, getString(title), v) }
        show(value)
        list.addView(label)
        list.addView(SeekBar(this).apply {
            this.max = max
            progress = value
            progressTintList = android.content.res.ColorStateList.valueOf(MID)
            thumbTintList = android.content.res.ColorStateList.valueOf(LIGHT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, fromUser: Boolean) = show(v)
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { onChange(progress) }
            })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun text(s: String, size: Float, color: Int) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setTextColor(WHITE)
        backgroundTintList = android.content.res.ColorStateList.valueOf(DARK)
        setOnClickListener { onClick() }
    }

    private fun centered(top: Int) = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        topMargin = top
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    // ---- Intents ----

    /** REQ-29: opens the system picker with KETTEN already selected. */
    private fun openWallpaperPicker() {
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(this, KettenLiveWallpaperService::class.java)
        )
        try {
            startActivity(direct)
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (e2: ActivityNotFoundException) {
                Toast.makeText(this, R.string.set_wallpaper_unavailable, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** REQ-33: the default browser with WEBSITE_URL. Only from here; the wallpaper never opens links. */
    private fun openWebsite() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WEBSITE_URL)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_browser, Toast.LENGTH_LONG).show()
        }
    }

    private fun versionName(): String = packageManager.getPackageInfo(packageName, 0).versionName ?: ""

    private companion object {
        val WHITE = Color.parseColor("#E6F4E9")
        val LIGHT = Color.parseColor("#A7CFAF")
        val MID = Color.parseColor("#589376")
        val DARK = Color.parseColor("#2B5843")
        val DIM = Color.parseColor("#3E6B55")

        /** The sheet: nearly black, a little of the scene shines through. */
        val SHEET = Color.parseColor("#EB000000")
    }
}
