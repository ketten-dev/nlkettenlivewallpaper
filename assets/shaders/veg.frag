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
varying float v_across;
varying vec2 v_uv;
varying vec4 v_region;
varying float v_emit;
uniform sampler2D u_atlas;
uniform vec2 u_led0;
uniform vec2 u_led1;
uniform float u_ledR;
uniform float u_ledOn;
uniform float u_ledGain;
uniform float u_ambient;     // ambient light of this layer: layer share × daylight × season
uniform float u_emitLight;   // how much of their own light glowing parts keep (time of day)
uniform float u_scale;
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
    vec2 art = gl_FragCoord.xy / u_scale;
    vec2 d0 = (art - u_led0) / u_ledR;
    vec2 d1 = (art - u_led1) / u_ledR;
    float led = u_ledOn * u_ledGain * (1.0 / (1.0 + dot(d0, d0)) + 1.0 / (1.0 + dot(d1, d1)));
    float light = v_emit > 0.5 ? u_emitLight + 0.3 * led : u_ambient + led;
    // Plants grow through the HUD block; behind its text they fall back into the dark.
    light *= mix(1.0, u_shadowDim, hudShadow(gl_FragCoord.xy));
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
        gl_FragColor = ta > 0.5 ? vec4(di, 0.0, 0.0, 1.0) : vec4(di, di, di, 1.0);
        return;
    }
    // Round: light falls off towards the edges of every stem, leaf and bud, a little brighter on one side.
    float vn = clamp(v_across, -1.0, 1.0);
    float shade = (0.45 + 0.55 * sqrt(max(0.0, 1.0 - vn * vn))) * (1.0 + 0.18 * vn);
    i *= mix(mix(1.0, shade, 0.5), shade, u_sparkle);
    i = min(i * light, 0.95);
    gl_FragColor = amber > 0.5 ? vec4(i, 0.0, 0.0, 1.0) : vec4(i, i, i, 1.0);
}
