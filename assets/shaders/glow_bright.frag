// Glow step 1, at a quarter of the screen: the bright parts of the coloured scene. Four taps average the 4×4 block.
#ifdef GL_ES
precision mediump float;
#endif
uniform sampler2D u_texture;   // scene: intensity in r; amber when g < 0.5·r
uniform sampler2D u_ramp;      // 256×2: row 0 green, row 1 amber
uniform vec2 u_target;         // size of this pass
varying vec2 v_texCoords;

vec3 colour(vec4 t) {
    float amber = t.g < 0.5 * t.r ? 1.0 : 0.0;
    vec3 c = texture2D(u_ramp, vec2(t.r * 255.0 / 256.0 + 0.5 / 256.0, amber > 0.5 ? 0.75 : 0.25)).rgb;
    return c * smoothstep(0.45, 0.95, t.r);
}

void main() {
    vec2 uv = gl_FragCoord.xy / u_target;
    vec2 d = 0.25 / u_target;
    vec3 c = colour(texture2D(u_texture, uv + vec2(-d.x, -d.y))) + colour(texture2D(u_texture, uv + vec2(d.x, -d.y)))
           + colour(texture2D(u_texture, uv + vec2(-d.x, d.y))) + colour(texture2D(u_texture, uv + vec2(d.x, d.y)));
    gl_FragColor = vec4(0.25 * c, 1.0);
}
