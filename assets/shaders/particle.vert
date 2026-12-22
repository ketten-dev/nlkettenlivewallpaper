// Season particles (SDD §6.4): quads in art px, already moved on the CPU.
attribute vec2 a_position;
attribute vec2 a_uv;         // shape 0/1: −1 … 1 inside the quad; along and across the leaf
attribute vec2 a_data;       // intensity (negative = amber), shape (0 dot, 1 crystal, 2 drawn leaf)
uniform mat4 u_projTrans;
varying vec2 v_uv;
varying vec2 v_data;

void main() {
    v_uv = a_uv;
    v_data = a_data;
    gl_Position = u_projTrans * vec4(a_position, 0.0, 1.0);
}
