package nl.ketten.livewallpaper.android

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import nl.ketten.livewallpaper.GyroFilter
import nl.ketten.livewallpaper.WallpaperEvents

/**
 * Gyro perspective (SDD §3.1, REQ-14). TYPE_GAME_ROTATION_VECTOR (no magnetometer: cheaper, no compass drift),
 * falling back to TYPE_ROTATION_VECTOR; without either the option is unavailable. Sampled at SENSOR_DELAY_UI and
 * registered only while the option is on AND the wallpaper is visible. A new horizon goes to the wallpaper at most
 * [maxFps] times a second, and only when it moved ([GyroFilter.STEP]). Main thread only.
 */
class GyroController(context: Context) : SensorEventListener {
    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor: Sensor? =
        sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val filter = GyroFilter()
    private val rotation = FloatArray(9)
    private val angles = FloatArray(3)
    private var events: WallpaperEvents? = null
    private var running = false
    private var lastNanos = 0L
    private var lastSentNanos = 0L

    /** Frame ceiling (setting `max_fps`). */
    var maxFps = 20

    val available get() = sensor != null

    /** Runs the sensor exactly when [wanted] (option on and wallpaper visible). */
    fun update(wanted: Boolean, events: WallpaperEvents?) {
        this.events = events
        val s = sensor
        if (wanted && !running && s != null && events != null) {
            filter.reset()
            lastNanos = 0L
            running = sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
            Log.i(TAG, "gyro on: ${s.name}, registered $running")
        } else if (!wanted && running) {
            sensors.unregisterListener(this)
            running = false
            events?.horizonChanged(0f, 0f)
            Log.i(TAG, "gyro off")
        }
    }

    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotation, e.values)
        SensorManager.getOrientation(rotation, angles)
        // angles: azimuth, pitch (tilt forward/back), roll (tilt left/right)
        val dt = if (lastNanos == 0L) 0f else (e.timestamp - lastNanos) / 1e9f
        lastNanos = e.timestamp
        val moved = filter.update(angles[2], angles[1], dt)
        if (!moved || e.timestamp - lastSentNanos < 1_000_000_000L / maxFps.coerceIn(15, 30)) return
        lastSentNanos = e.timestamp
        // Tilting the top of the phone away raises the horizon; tilting right shows more of the left.
        events?.horizonChanged(filter.x, -filter.y)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private companion object {
        const val TAG = "KETTEN"
    }
}
