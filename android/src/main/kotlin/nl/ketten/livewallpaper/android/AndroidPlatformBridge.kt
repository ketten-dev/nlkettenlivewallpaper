package nl.ketten.livewallpaper.android

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.app.KeyguardManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.badlogic.gdx.Gdx
import nl.ketten.livewallpaper.WallpaperSettings
import nl.ketten.livewallpaper.PlatformBridge
import nl.ketten.livewallpaper.WallpaperEvents

/**
 * Battery and time come from dynamically registered receivers (SDD §3.1), and only while the
 * wallpaper is visible: hidden means no wake-ups at all. All calls happen on the main thread.
 */
class AndroidPlatformBridge(private val context: Context) : PlatformBridge {
    private var events: WallpaperEvents? = null
    private var visible = false
    private var registered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            events?.batteryChanged(batteryPercent(intent), plugged(intent))
        }
    }

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            events?.timeChanged()
        }
    }

    /** Animation frames (SDD §7): one reused runnable on the main looper, no extra thread, nothing while hidden. */
    private val handler = Handler(Looper.getMainLooper())
    private val frame = Runnable { if (visible) Gdx.graphics.requestRendering() }

    override fun requestFrameIn(delayMs: Long) {
        if (!visible) return
        handler.removeCallbacks(frame)
        handler.postDelayed(frame, delayMs)
    }

    override fun settings(): WallpaperSettings = Settings.read(context)

    override fun saveLedsOut(out: Int) = Settings.edit(context) { putInt(Settings.LEDS_OUT, out) }

    override fun keyguardLocked(): Boolean =
        (context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

    /** Lowest edge of the top cutout (API 29+: Display.getCutout); 0 without one. */
    override fun cutoutTopPx(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        val cutout = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.cutout ?: return 0
        return cutout.boundingRects.filter { it.top <= 0 }.maxOfOrNull { it.bottom } ?: 0
    }

    /**
     * SDD §3.3: settings take effect at once. Held as a field: SharedPreferences keeps listeners weakly.
     * The settings screen runs in the same process, so every change arrives here.
     */
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        events?.settingsChanged()
        updateGyro()
    }

    private val gyro = GyroController(context)

    /** REQ-14: the sensor runs only while the option is on and the wallpaper is visible. */
    private fun updateGyro() {
        val s = Settings.read(context)
        gyro.maxFps = s.maxFps
        gyro.update(visible && s.gyroEnabled && events != null, events)
    }

    /** Unlocking (SDD §5.4): the clock comes back. Locking shows up as hidden → visible, see setVisible. */
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            events?.lockChanged()
        }
    }

    override fun languageCode(): String = context.resources.configuration.locales[0].language

    override fun attach(events: WallpaperEvents) {
        // LibGDX calls create() on the GL thread; receivers belong on the main thread.
        android.os.Handler(context.mainLooper).post {
            this.events = events
            if (visible) {
                startSources()
                updateGyro()
            }
        }
    }

    /** A tap on an empty spot of the home screen; from the engine, main thread. */
    fun tapped(x: Int, y: Int) {
        if (visible) events?.tapped(x, y)
    }

    private fun plugged(intent: Intent) = intent.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0

    /** Called by the service whenever the combined visibility of its engines changes. */
    fun setVisible(visible: Boolean) {
        if (visible == this.visible) return
        this.visible = visible
        if (visible) {
            events?.visibilityChanged(true)
            startSources()
            updateGyro()
        } else {
            handler.removeCallbacks(frame)
            updateGyro()
            stopSources()
            events?.visibilityChanged(false)
        }
    }

    private fun startSources() {
        val e = events ?: return
        if (registered) return
        // ACTION_BATTERY_CHANGED is sticky: registering returns the current value at once.
        val sticky = register(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        e.batteryChanged(if (sticky != null) batteryPercent(sticky) else -1, sticky != null && plugged(sticky))
        register(timeReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        register(unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))
        // Settings changed while hidden are read on becoming visible; while visible they arrive here at once.
        Settings.prefs(context).registerOnSharedPreferenceChangeListener(prefsListener)
        registered = true
        e.timeChanged() // the minute may have changed while hidden
        Log.i(TAG, "event sources started")
    }

    private fun stopSources() {
        if (!registered) return
        context.unregisterReceiver(batteryReceiver)
        context.unregisterReceiver(timeReceiver)
        context.unregisterReceiver(unlockReceiver)
        Settings.prefs(context).unregisterOnSharedPreferenceChangeListener(prefsListener)
        registered = false
        Log.i(TAG, "event sources stopped")
    }

    // Only system broadcasts are registered here; the export flag exists from API 33 and is passed there.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun register(receiver: BroadcastReceiver, filter: IntentFilter): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }

    private fun batteryPercent(intent: Intent): Int {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level < 0 || scale <= 0) -1 else level * 100 / scale
    }

    private companion object {
        const val TAG = "KETTEN"
    }
}
