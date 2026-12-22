package nl.ketten.livewallpaper

import java.time.LocalDateTime

/**
 * Day cycle and layer phasing (SDD §6.1). Pure functions of the clock: no stored state, so clock
 * changes and time-zone switches are correct by themselves.
 *
 *   07:00–22:00:  g = (t − 420) / 900
 *   22:00–07:00:  g = 1 − (minutes since 22:00) / 540
 *   p_i = clamp((g − start_i) / (end_i − start_i), 0, 1)
 *   v_i = b_i + (1 − b_i) · smoothstep(p_i)
 */
object GrowthClock {
    /** Per layer (back to front, see DepthModel): start and end of its growth in g, and its permanent base b_i. */
    val LAYER_START = floatArrayOf(0.00f, 0.00f, 0.00f, 0.00f, 0.04f, 0.10f)
    val LAYER_END = floatArrayOf(0.60f, 0.65f, 0.72f, 0.80f, 0.90f, 1.00f)
    val LAYER_BASE = floatArrayOf(0.10f, 0.10f, 0.10f, 0.10f, 0.08f, 0.05f)

    private const val GROW_START = 420f // 07:00
    private const val GROW_END = 1320f // 22:00
    private const val NIGHT = 540f // 22:00 → 07:00

    /** g for [minutes] since midnight; fractions allowed, any value is taken modulo one day. */
    fun growth(minutes: Float): Float {
        val t = ((minutes % 1440f) + 1440f) % 1440f
        if (t in GROW_START..GROW_END) return (t - GROW_START) / (GROW_END - GROW_START)
        val sinceEnd = if (t > GROW_END) t - GROW_END else t + 1440f - GROW_END
        return (1f - sinceEnd / NIGHT).coerceIn(0f, 1f)
    }

    fun growth(time: LocalDateTime): Float = growth(time.hour * 60f + time.minute + time.second / 60f)

    /** v_i: the visible part of the growth of [layer] (back to front, see DepthModel) at growth [g]. */
    fun layerVisible(g: Float, layer: Int): Float {
        val p = ((g - LAYER_START[layer]) / (LAYER_END[layer] - LAYER_START[layer])).coerceIn(0f, 1f)
        val b = LAYER_BASE[layer]
        return b + (1f - b) * p * p * (3f - 2f * p)
    }

    /** yyyyMMdd of the growth day, which runs from 07:00 to 07:00 (SDD §3.2). */
    fun dayKey(time: LocalDateTime): Int {
        val d = if (time.hour < 7) time.toLocalDate().minusDays(1) else time.toLocalDate()
        return d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
    }
}
