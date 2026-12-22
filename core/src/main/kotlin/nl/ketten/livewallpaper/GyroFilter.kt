package nl.ketten.livewallpaper

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp

/**
 * Tilt to horizon (SDD §3.1): from the phone's roll and pitch (radians) to horizonX and horizonY in −1..1.
 *
 * - The neutral position follows slowly how the phone is held (time constant [NEUTRAL_TAU] s), so only tilting
 *   moves the scene and a phone held still settles back to 0.
 * - ±[FULL_TILT] from neutral is ±1, clipped.
 * - A low-pass filter ([SMOOTH_TAU] s) takes out the sensor's jitter.
 * Pure Kotlin: the Android GyroController feeds it, the tests drive it directly. Allocates nothing.
 */
class GyroFilter {
    var x = 0f
        private set
    var y = 0f
        private set
    private var neutralRoll = 0f
    private var neutralPitch = 0f
    private var started = false

    /** Forget the neutral position: the next sample is the new neutral (sensor (re)started). */
    fun reset() {
        started = false
        x = 0f
        y = 0f
    }

    /** One sample after [dt] seconds. Returns true when the output moved by more than [STEP] (worth a frame). */
    fun update(roll: Float, pitch: Float, dt: Float): Boolean {
        if (!started) {
            neutralRoll = roll
            neutralPitch = pitch
            started = true
            return false
        }
        val d = dt.coerceIn(0f, 0.5f)
        val n = 1f - exp(-d / NEUTRAL_TAU)
        neutralRoll = wrap(neutralRoll + wrap(roll - neutralRoll) * n)
        neutralPitch += (pitch - neutralPitch) * n
        val tx = (wrap(roll - neutralRoll) / FULL_TILT).coerceIn(-1f, 1f)
        val ty = ((pitch - neutralPitch) / FULL_TILT).coerceIn(-1f, 1f)
        val s = 1f - exp(-d / SMOOTH_TAU)
        val nx = x + (tx - x) * s
        val ny = y + (ty - y) * s
        val moved = abs(nx - x) > STEP || abs(ny - y) > STEP
        x = nx
        y = ny
        return moved
    }

    companion object {
        /** ±25° = ±1 (SDD §3.1). */
        const val FULL_TILT = (25.0 * PI / 180.0).toFloat()
        const val NEUTRAL_TAU = 3f
        const val SMOOTH_TAU = 0.12f

        /** Below this change no new frame is asked: a phone lying still costs nothing. */
        const val STEP = 0.002f

        private fun wrap(a: Float): Float {
            var v = a
            val tau = (2.0 * PI).toFloat()
            while (v > PI) v -= tau
            while (v < -PI) v += tau
            return v
        }
    }
}
