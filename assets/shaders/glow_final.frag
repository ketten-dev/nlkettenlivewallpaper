// Output: scene intensity through the colour ramp (green or amber), plus the near and wide glow. A tiny screen-space
// noise breaks the banding of 8-bit gradients on AMOLED screens.
#ifdef GL_ES
precision mediump float;
#endif
uniform sampler2D u_texture;   // scene
uniform sampler2D u_ramp;
uniform sampler2D u_glow;      // quarter, blurred
uniform sampler2D u_wide;      // eighth, blurred
uniform vec2 u_target;
uniform float u_glowNear;
uniform float u_glowWide;
varying vec2 v_texCoords;

void main() {
    vec2 uv = gl_FragCoord.xy / u_target;
    vec4 t = texture2D(u_texture, uv);
    float amber = t.g < 0.5 * t.r ? 1.0 : 0.0;
    vec3 c = texture2D(u_ramp, vec2(t.r * 255.0 / 256.0 + 0.5 / 256.0, amber > 0.5 ? 0.75 : 0.25)).rgb;
    c += texture2D(u_glow, uv).rgb * u_glowNear + texture2D(u_wide, uv).rgb * u_glowWide;
    // The faintest glow goes out completely: those pixels stay off on AMOLED.
    c = max(c - 0.010, 0.0);
    float n = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
    gl_FragColor = vec4(c + n / 255.0, 1.0);
}
