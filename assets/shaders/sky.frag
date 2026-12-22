// The light on the horizon (SkyRenderer): a dome of LED dots and a haze that falls off to exactly 0.
#ifdef GL_ES
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#endif
uniform vec2 u_centre;   // vanishing point, screen px
uniform vec2 u_haze;     // reach of the haze, screen px
uniform float u_radius;  // dome
uniform float u_cell;    // pitch of its dots
uniform float u_light;
uniform float u_on;            // the lamp: 0 = out, only a trace of it stays
uniform vec4 u_shadow[8];      // HUD shadow, as in veg.frag
uniform float u_shadowN;
uniform float u_shadowFeather;
uniform float u_shadowDim;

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
    vec2 d = gl_FragCoord.xy - u_centre;
    float haze = max(0.0, 1.0 - length(d / u_haze));
    float i = 0.44 * haze * haze * u_light;
    vec2 cell = d / u_cell;
    float r = length((floor(cell) + 0.5) * u_cell) / u_radius;
    if (r < 1.0) {
        float dot0 = 1.0 - smoothstep(0.30, 0.46, length(fract(cell) - 0.5));
        i = max(i, mix(0.25, mix(0.95, 0.6, r), dot0) * (0.6 + 0.4 * u_light));
    }
    i *= mix(0.28, 1.0, u_on);
    i *= mix(1.0, u_shadowDim, hudShadow(gl_FragCoord.xy));
    gl_FragColor = vec4(i, i, i, 1.0);
}
