// Glow step 2: separable Gaussian blur, 9 taps (linear sampling), along u_dir.
#ifdef GL_ES
precision mediump float;
#endif
uniform sampler2D u_texture;
uniform vec2 u_target;
uniform vec2 u_dir;            // texel step, e.g. (1.5 / w, 0)
varying vec2 v_texCoords;

void main() {
    vec2 uv = gl_FragCoord.xy / u_target;
    vec3 c = texture2D(u_texture, uv).rgb * 0.2270;
    c += (texture2D(u_texture, uv + u_dir).rgb + texture2D(u_texture, uv - u_dir).rgb) * 0.1946;
    c += (texture2D(u_texture, uv + 2.0 * u_dir).rgb + texture2D(u_texture, uv - 2.0 * u_dir).rgb) * 0.1216;
    c += (texture2D(u_texture, uv + 3.0 * u_dir).rgb + texture2D(u_texture, uv - 3.0 * u_dir).rgb) * 0.0540;
    c += (texture2D(u_texture, uv + 4.0 * u_dir).rgb + texture2D(u_texture, uv - 4.0 * u_dir).rgb) * 0.0162;
    gl_FragColor = vec4(c, 1.0);
}
