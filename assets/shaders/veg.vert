// Vegetation (SDD §6.2): growth runs in the shader, no CPU work per frame.
//   f      = clamp((v_i − t0) / (t1 − t0), 0, 1)
//   screen = mix(anchor, target, smoothstep(f)) + offset + round((1 − s_i)·Δ)
// A stem grows from its start, a leaf unfolds from its base; before its birth (f = 0) a part collapses onto its
// anchor and is invisible. u_shift is the layer's displacement in whole art pixels (DepthModel.displacement).
// Secondary growth: stem widths (the offsets) grow from 1× to a_grow.x× between the stem's birth and a_grow.y, the
// birth of the last shoot above it, so a trunk thickens as its vine gets longer.
attribute vec2 a_anchor;
attribute vec2 a_target;
attribute vec2 a_offset;     // art px: half-widths of stems
attribute vec2 a_time;       // t0, t1
attribute float a_intensity;
attribute float a_wind;      // 0 at the foot, 1 high up; wind follows in phase 5
attribute vec2 a_grow;       // thickening factor, tEnd
attribute float a_rim;       // backlight response: 1 edges and thin stems, 0 leaf fill
uniform mat4 u_projTrans;
uniform float u_v;
uniform vec2 u_shift;
uniform float u_base;        // b_i: the base is already fully there at g = 0
varying float v_intensity;
varying float v_rim;

void main() {
    float f = clamp((u_v - a_time.x) / max(a_time.y - a_time.x, 0.00001), 0.0, 1.0);
    float e = f * f * (3.0 - 2.0 * f);
    float born = max(a_time.y, u_base);
    float grow = clamp((u_v - born) / max(a_grow.y - born, 0.00001), 0.0, 1.0);
    float thick = mix(1.0, a_grow.x, grow);
    vec2 p = f > 0.0 ? mix(a_anchor, a_target, e) + a_offset * thick : a_anchor;
    v_intensity = a_intensity + 0.0 * a_wind;
    v_rim = a_rim;
    gl_Position = u_projTrans * vec4(p + u_shift, 0.0, 1.0);
}
