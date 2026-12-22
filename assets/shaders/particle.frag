// Season particles into the intensity FBO, added to what lies behind (glowing points, crystals, falling leaves).
#ifdef GL_ES
precision mediump float;
#endif
varying vec2 v_uv;
varying vec2 v_data;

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
        // A falling leaf, drawn like the leaves on the vines: two halves, a midrib and side veins.
        float u = clamp(0.5 * v_uv.x + 0.5, 0.0, 1.0);
        float y = v_uv.y + 0.12 * sin(3.0 * v_uv.x);
        float hw = 0.42 * sin(3.14159 * pow(u, 0.72));
        float body = 1.0 - smoothstep(hw - 0.05, hw, abs(y));
        float rib = 1.0 - smoothstep(0.02, 0.07, abs(y));
        float vein = 1.0 - smoothstep(0.1, 0.3, abs(fract((u - 0.6 * abs(y)) * 6.0) - 0.5));
        a = body * ((y > 0.0 ? 0.62 : 0.4) + max(0.38 * rib, 0.2 * vein));
    }
    if (a < 0.03) discard;
    i *= a;
    gl_FragColor = amber > 0.5 ? vec4(i, 0.0, 0.0, 1.0) : vec4(i, i, i, 1.0);
}
