// Vegetation into the intensity FBO, after the original KETTEN artwork (SDD §6.2, phase 5 light model).
// - Intensity: the mesh gives each part its brightness (its "albedo"); negative values are amber, written as
//   (I, 0, 0). Drawn parts (atlas) take the texel as brightness, times the part's gain.
// - Light: a part that glows by itself (v_emit 1: nodes, buds, charms, sparks) keeps most of its light; everything
//   else is lit: by the ambient light of its layer (time of day × season) and by the two LEDs, a soft falloff
//   1 / (1 + (d / R)²) around each LED. With the LEDs off, what stood in their light goes dark.
// gl_FragCoord is in screen pixels (the FBO has the screen size); LED points are in art px, u_scale converts.
#ifdef GL_ES
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#endif
varying float v_intensity;
varying float v_rim;
varying vec2 v_local;
varying float v_half;
varying float v_across;
varying vec2 v_uv;
varying vec4 v_region;
varying float v_emit;
uniform sampler2D u_atlas;
uniform vec2 u_led0;
uniform vec2 u_led1;
uniform float u_ledR;
uniform vec2 u_ledOn;         // brightness of each LED
uniform float u_ledGain;
uniform vec3 u_climb;         // front layers: how far the light of the left and right LED has climbed (0..1), and 1 / art width
uniform float u_artH;
uniform float u_ambient;     // ambient light of this layer: layer share × daylight × season
uniform float u_emitLight;   // how much of their own light glowing parts keep (time of day)
uniform float u_scale;
uniform vec3 u_tap;           // ring of light after a tap: centre and radius in screen px; radius < 0 = none
uniform float u_tapGain;
uniform vec3 u_tile;          // pixel style: origin of this layer in the matrix texture and screen px per texel; 0, 0, 1 = screen
uniform float u_fine;         // 1: flowing style with fine structure and soft edges, 0: pixel style (MatrixPass)
uniform float u_rowLed;       // avenue rows: the BioLight at each foot; v_rim is the share a part receives
uniform float u_ground;       // foot of this row and height of its trees, art px
uniform float u_treeH;
uniform float u_pulse;        // energy pulse rising through the trees: 0 at the foot, 1 at the top
uniform float u_pulseGain;
uniform float u_sparkle;
uniform vec4 u_shadow[8];     // HUD shadow: rectangles x0 y0 x1 y1 in screen px
uniform float u_shadowN;      // valid rectangles
uniform float u_shadowFeather; // soft edge in screen px
uniform float u_shadowDim;    // light left behind the text

// 1 inside a HUD shadow rectangle, falling off softly over u_shadowFeather around it, 0 elsewhere.
float hudShadow(vec2 p) {
    float sh = 0.0;
    for (int j = 0; j < 8; j++) {
        if (float(j) >= u_shadowN) break;
        vec4 r = u_shadow[j];
        vec2 d = abs(p - 0.5 * (r.xy + r.zw)) - 0.5 * (r.zw - r.xy);
        float dist = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
        sh = max(sh, 1.0 - smoothstep(0.0, u_shadowFeather, dist));
    }
    return sh;
}

void main() {
    vec2 frag = (gl_FragCoord.xy - u_tile.xy) * u_tile.z;
    float thread = v_emit > 0.5 ? 1.0 : 0.0;   // light threads stay solid in the pixel style
    vec2 art = frag / u_scale;
    vec2 d0 = (art - u_led0) / u_ledR;
    vec2 d1 = (art - u_led1) / u_ledR;
    float led = u_ledGain * (u_ledOn.x / (1.0 + dot(d0, d0)) + u_ledOn.y / (1.0 + dot(d1, d1)));
    float light = v_emit > 0.5 ? u_emitLight + 0.3 * led : u_ambient + max(led, u_rowLed * v_rim);
    float q = ((art.y - u_ground) / u_treeH - u_pulse) * 7.0;
    light *= 1.0 + u_pulseGain * exp(-q * q);
    if (u_tap.z >= 0.0) {
        float r = (length(frag - u_tap.xy) - u_tap.z) / (28.0 * u_scale);
        light *= 1.0 + 1.6 * u_tapGain * exp(-r * r);
    }
    // Each LED feeds the plants on its side: switched on, the light climbs from the root to the top.
    float reach = mix(u_climb.x, u_climb.y, smoothstep(0.4, 0.6, art.x * u_climb.z));
    if (reach < 1.0) {
        float a = (reach * 1.3 - art.y / u_artH) / 0.3;
        light *= mix(0.2, 1.0, clamp(a, 0.0, 1.0));
        light *= 1.0 + 1.2 * smoothstep(0.0, 0.08, reach) * exp(-(a - 0.5) * (a - 0.5) * 9.0);
    }
    // Plants grow through the HUD block; behind its text they fall back into the dark.
    light *= mix(1.0, u_shadowDim, hudShadow(frag));
    float amber = v_intensity < 0.0 ? 1.0 : 0.0;
    float i = abs(v_intensity);
    if (v_region.z > 0.0) {
        // Drawn part: the drawing has its own shading and dots; empty texels let what lies behind show.
        vec2 uv = v_region.xy + v_region.zw * vec2(clamp(v_uv.x, 0.0, 1.0), fract(v_uv.y));
        vec4 t = texture2D(u_atlas, uv);
        float ta = max(amber, t.r > t.g + 0.1 ? 1.0 : 0.0);
        float ti = max(t.r, t.g);
        if (ti < 0.06) discard;
        float di = min(ti * i * light, 1.0);
        gl_FragColor = ta > 0.5 ? vec4(di, 0.0, thread, 1.0) : vec4(di, di, thread, 1.0);
        return;
    }
    // Round: light falls off towards the edges of every stem, leaf and bud, a little brighter on one side.
    float vn = clamp(v_across, -1.0, 1.0);
    float shade = (0.45 + 0.55 * sqrt(max(0.0, 1.0 - vn * vn))) * (1.0 + 0.18 * vn);
    i *= mix(mix(1.0, shade, 0.5), shade, u_sparkle);
    // Fine structure on the parts that say what they are (v_uv.x: 1 leaf, 2 wood, 3 cap, 4 stalk), in px of the screen.
    float px = v_half * u_scale;
    float side = abs(vn) * px;
    if (u_fine < 0.5) {
    } else if (v_uv.x > 3.5) {
        // Stalk: pale and smooth, with faint long fibres.
        i *= 0.86 + 0.16 * sin(vn * 14.0 + 0.5 * sin(v_local.x * 0.05));
    } else if (v_uv.x > 2.5) {
        // Mushroom cap: light from above, a dark band and a thin lit edge below, fine streaks down the dome.
        float streak = 0.5 + 0.5 * sin(v_local.x * 0.55 + 0.8 * sin(vn * 4.0));
        i *= 0.26 + 0.66 * smoothstep(-0.9, 0.95, vn) + 0.10 * streak * (1.0 - vn * vn);
        i *= 1.0 + 0.7 * smoothstep(px - 3.5, px - 0.8, side);
    } else if (v_uv.x > 1.5) {
        // Bark: fibres along the stem that wind slowly around it.
        float f = vn * 5.0 + 0.8 * sin(v_local.x * 0.061) + 0.22 * sin(v_local.x * 0.23 + vn * 4.0);
        i *= 0.66 + 0.42 * smoothstep(0.1, 0.9, abs(fract(f) - 0.5) * 2.0);
    } else if (v_uv.x > 0.5) {
        // Leaf: one half catches the light; midrib and side veins drawn thin, like traces on a board.
        i *= mix(0.62, 1.0, smoothstep(-1.5, 1.5, vn * px));
        // Side veins bend towards the tip; distance to the nearest one in screen px.
        float w = (v_local.x - 1.1 * abs(v_local.y) + 0.35 * abs(vn * v_local.y)) / 8.5;
        float gap = (0.5 - abs(fract(w) - 0.5)) * 8.5 * u_scale;
        float vein = 0.42 * (1.0 - smoothstep(0.3, 1.8, gap)) * smoothstep(0.5, 3.0, side) * (1.0 - 0.75 * abs(vn));
        float rib = 0.9 * (1.0 - smoothstep(0.6, 2.2, side));
        float edge = 0.3 * smoothstep(px - 2.4, px - 0.8, side);
        i *= 0.78 + max(max(vein, rib), edge);
    }
    // A light: a hot core in a coloured bead.
    if (v_uv.x < -0.5) i *= 0.62 + 0.6 * (1.0 - smoothstep(0.0, 0.75, length(v_local) / max(v_half, 0.01)));
    // Strong light rolls off, so near the LEDs the drawing stays visible.
    float lit = i * light;
    if (v_emit > 0.5) i = min(1.25 * lit, 1.0);
    else i = lit < 0.45 ? lit : 0.45 + 0.45 * (1.0 - exp(-(lit - 0.45) / 0.45));
    // Soft edge of one screen pixel, so curves stay smooth.
    float cover = v_uv.x < -0.5 ? clamp(px - length(v_local) * u_scale + 0.5, 0.0, 1.0) : clamp(px - side + 0.5, 0.0, 1.0);
    if (u_fine < 0.5) cover = 1.0;
    gl_FragColor = amber > 0.5 ? vec4(i, 0.0, thread, cover) : vec4(i, i, thread, cover);
}
