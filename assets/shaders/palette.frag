// Palette pass (SDD §4.2): intensity FBO -> six palette colours with 4x4 Bayer dithering.
//   index = clamp(floor(I * 5 + bayer(x, y)), 0, 5)
// The art pixel is derived from gl_FragCoord, not from the interpolated texture coordinate,
// so every p x p screen block reads the same texel and the same Bayer threshold (REQ-03).
#ifdef GL_ES
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#endif

uniform sampler2D u_texture;   // intensity FBO, I in the red channel
uniform sampler2D u_palette;   // 6 x 1, Nearest
uniform vec2 u_artSize;        // FBO size in art pixels
uniform float u_pixelSize;     // screen pixels per art pixel (1..4)
varying vec2 v_texCoords;

// 2x2 Bayer: (0,0)=0 (1,0)=2 (0,1)=3 (1,1)=1
float bayer2(vec2 a) {
    return mod(2.0 * a.x + 3.0 * a.y, 4.0);
}

// 4x4 Bayer threshold in (0, 1), anchored to the art-pixel grid.
float bayer4(vec2 art) {
    vec2 lo = mod(art, 2.0);
    vec2 hi = mod(floor(art * 0.5), 2.0);
    return (4.0 * bayer2(lo) + bayer2(hi) + 0.5) / 16.0;
}

void main() {
    vec2 art = floor(gl_FragCoord.xy / u_pixelSize);
    float intensity = texture2D(u_texture, (art + 0.5) / u_artSize).r;
    float index = clamp(floor(intensity * 5.0 + bayer4(art)), 0.0, 5.0);
    gl_FragColor = vec4(texture2D(u_palette, vec2((index + 0.5) / 6.0, 0.5)).rgb, 1.0);
}
