// PCB (SDD §5.2): every vertex is an anchor in the board plane at depth s, projected with the
// shared depth model, plus a screen-space offset in art pixels (minimum width in the distance).
//   screen = VP0 + (p0 − VP0)·s + round((1 − s)·Δ) + offset
// The rounding matches DepthModel.displacement, so the board moves in whole art pixels (REQ-11).
attribute vec2 a_position;    // anchor p0 (front plane, art px)
attribute float a_depth;      // s, 0.10 .. 1.0
attribute vec2 a_offset;      // art px, not scaled
attribute float a_intensity;  // exact tint k/5
uniform mat4 u_projTrans;
uniform vec2 u_vp0;
uniform vec2 u_delta;
varying float v_intensity;

void main() {
    vec2 p = u_vp0 + (a_position - u_vp0) * a_depth + floor((1.0 - a_depth) * u_delta + 0.5) + a_offset;
    v_intensity = a_intensity;
    gl_Position = u_projTrans * vec4(p, 0.0, 1.0);
}
