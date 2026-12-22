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
attribute vec3 a_local;      // local frame of the object: u along (art px), v across (−1 … 1), half-width (art px)
attribute vec2 a_uv;         // drawn parts: uv inside the atlas region (v wraps)
attribute vec4 a_region;     // drawn parts: region in the atlas (x, y, w, h); w = 0 for shaded parts
attribute float a_emit;      // 1: glows by itself (nodes, buds, charms); 0: lit by ambient light and LEDs
uniform mat4 u_projTrans;
uniform float u_v;
uniform vec2 u_shift;
uniform float u_base;        // b_i: the base is already fully there at g = 0
uniform float u_windPhase;   // wind (SDD §6.3): t·ω_i + φ_i
uniform float u_windAmp;     // A_i in art px with the gust; 0 = no wind
varying float v_intensity;
varying float v_rim;
varying vec2 v_local;        // art px along and across the object, across scaled with the thickening
varying float v_half;        // half-width here, art px
varying float v_across;      // −1 … 1 across the object
varying vec2 v_uv;
varying vec4 v_region;
varying float v_emit;

void main() {
    float f = clamp((u_v - a_time.x) / max(a_time.y - a_time.x, 0.00001), 0.0, 1.0);
    float e = f * f * (3.0 - 2.0 * f);
    float born = max(a_time.y, u_base);
    float grow = clamp((u_v - born) / max(a_grow.y - born, 0.00001), 0.0, 1.0);
    float thick = mix(1.0, a_grow.x, grow);
    vec2 p = f > 0.0 ? mix(a_anchor, a_target, e) + a_offset * thick : a_anchor;
    // Wind: Δx = sin(t·ω + φ + x·k) · A · windWeight²; the foot (weight 0) never moves (REQ-13).
    p.x += sin(u_windPhase + p.x * 0.006) * u_windAmp * a_wind * a_wind;
    v_intensity = a_intensity;
    v_emit = a_emit;
    v_rim = a_rim;
    v_local = vec2(a_local.x, a_local.y * a_local.z * thick);
    v_half = a_local.z * thick;
    v_across = a_local.y;
    v_uv = a_uv;
    v_region = a_region;
    gl_Position = u_projTrans * vec4(p + u_shift, 0.0, 1.0);
}
