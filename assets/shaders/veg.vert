// Vegetation (SDD §6.2): growth runs in the shader, no CPU work per frame.
//   f      = clamp((v_i − t0) / (t1 − t0), 0, 1)
//   screen = mix(anchor, target, smoothstep(f)) + offset + round((1 − s_i)·Δ)
// A stem grows from its start, a leaf unfolds from its base; before its birth (f = 0) a part collapses onto its
// anchor and is invisible. u_shift is the layer's displacement in whole art pixels (DepthModel.displacement).
attribute vec2 a_anchor;
attribute vec2 a_target;
attribute vec2 a_offset;     // art px: half-widths of stems
attribute vec2 a_time;       // t0, t1
attribute float a_intensity;
attribute float a_wind;      // 0 at the foot, 1 high up; wind follows in phase 5
uniform mat4 u_projTrans;
uniform float u_v;
uniform vec2 u_shift;
varying float v_intensity;

void main() {
    float f = clamp((u_v - a_time.x) / max(a_time.y - a_time.x, 0.00001), 0.0, 1.0);
    float e = f * f * (3.0 - 2.0 * f);
    vec2 p = f > 0.0 ? mix(a_anchor, a_target, e) + a_offset : a_anchor;
    v_intensity = a_intensity + 0.0 * a_wind;
    gl_Position = u_projTrans * vec4(p + u_shift, 0.0, 1.0);
}
