// One plant layer as a character matrix that stands still on the screen (MatrixPass): the layer was drawn at two
// texels per cell; every cell takes what its four texels found and shows it as a small glyph. Light threads (b = 1)
// burn as solid blocks. A tap sends a ring of light over the cells, on the front layer over the empty ones too.
#ifdef GL_ES
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#endif
uniform sampler2D u_layers;
uniform vec2 u_size;      // of the texture, texels
uniform vec4 u_tile;      // this layer in it: x, y, w, h in texels
uniform float u_cell;     // screen px
uniform float u_detail;   // 1: cells large enough for glyphs, 0: plain dots
uniform vec3 u_tap;       // centre in screen px, radius; radius < 0 = no tap
uniform float u_tapGain;
uniform float u_empty;    // 1: the ring also shows on empty cells

vec4 texel(vec2 t) {
    return texture2D(u_layers, (u_tile.xy + clamp(t, vec2(0.5), u_tile.zw - 0.5)) / u_size);
}

void main() {
    vec2 cell = floor(gl_FragCoord.xy / u_cell);
    vec2 p = gl_FragCoord.xy / u_cell - cell;
    vec2 t = cell * 2.0;
    vec4 a = texel(t + vec2(0.5, 0.5));
    vec4 b = texel(t + vec2(1.5, 0.5));
    vec4 c = texel(t + vec2(0.5, 1.5));
    vec4 d = texel(t + vec2(1.5, 1.5));
    float n = a.a + b.a + c.a + d.a;
    float thread = max(max(a.b * a.a, b.b * b.a), max(c.b * c.a, d.b * d.a));
    float h = fract(sin(dot(cell, vec2(12.9898, 78.233))) * 43758.5453);

    float ring = 0.0;
    if (u_tap.z >= 0.0) {
        float q = (length((cell + 0.5) * u_cell - u_tap.xy) - u_tap.z) / (7.0 * u_cell);
        ring = u_tapGain * exp(-q * q);
    }
    vec2 e = abs(p - 0.5);
    if (n < 1.5 && thread < 0.5) {
        float i = u_empty * ring * 0.55 * (0.4 + 0.6 * h) * (1.0 - smoothstep(0.10, 0.2, length(p - 0.5)));
        if (i < 0.03) discard;
        gl_FragColor = vec4(i, i, i, 1.0);
        return;
    }
    float amber = 0.0;
    float i;
    if (thread > 0.5) {
        // The brightest thread wins from the wood behind it.
        vec4 m = a;
        if (b.b * b.r > m.b * m.r) m = b;
        if (c.b * c.r > m.b * m.r) m = c;
        if (d.b * d.r > m.b * m.r) m = d;
        i = m.r * (1.0 - smoothstep(0.27, 0.40, max(e.x, e.y)));
        amber = m.g < 0.5 * m.r ? 1.0 : 0.0;
    } else {
        i = (a.r + b.r + c.r + d.r) / n;
        amber = (a.g + b.g + c.g + d.g) < 0.5 * (a.r + b.r + c.r + d.r) ? 1.0 : 0.0;
        i *= 0.72 + 0.5 * h;
        float frame = 1.0 - smoothstep(0.40, 0.47, max(e.x, e.y));
        // Three glyphs of 3x3 points: full, a cross, and a ring; brighter cells fill up.
        vec2 g = floor(p * 3.0);
        vec2 f = abs(fract(p * 3.0) - 0.5);
        float point = 1.0 - smoothstep(0.28, 0.46, max(f.x, f.y));
        float odd = mod(g.x + g.y, 2.0);
        float mid = (g.x == 1.0 && g.y == 1.0) ? 1.0 : 0.0;
        float on = h < 0.4 ? 1.0 : (h < 0.75 ? 1.0 - odd : 1.0 - mid);
        float glyph = mix(mix(0.42, 0.30, u_detail), 1.25, point * on);
        i *= frame * mix(1.0, glyph, u_detail);
    }
    i = min(i * (1.0 + 1.6 * ring), 1.0);
    gl_FragColor = amber > 0.5 ? vec4(i, 0.0, 0.0, 1.0) : vec4(i, i, i, 1.0);
}
