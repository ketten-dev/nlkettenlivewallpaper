// Season particles into the intensity FBO, added to what lies behind (glowing points, crystals, falling leaves).
#ifdef GL_ES
precision mediump float;
#endif
varying vec2 v_uv;
varying vec2 v_data;
uniform sampler2D u_atlas;

void main() {
    float amber = v_data.x < 0.0 ? 1.0 : 0.0;
    float i = abs(v_data.x);
    float a;
    if (v_data.y < 0.5) {
        // A soft round point.
        float r = length(v_uv);
        a = 1.0 - smoothstep(0.25, 1.0, r);
    } else if (v_data.y < 1.5) {
        // A crystal: a bright heart with four thin arms.
        vec2 q = abs(v_uv);
        float arm = (1.0 - smoothstep(0.08, 0.2, min(q.x, q.y))) * (1.0 - max(q.x, q.y));
        a = max(arm, 1.0 - smoothstep(0.1, 0.35, length(v_uv)));
    } else {
        vec4 t = texture2D(u_atlas, v_uv);
        a = max(t.r, t.g);
    }
    if (a < 0.03) discard;
    i *= a;
    gl_FragColor = amber > 0.5 ? vec4(i, 0.0, 0.0, 1.0) : vec4(i, i, i, 1.0);
}
