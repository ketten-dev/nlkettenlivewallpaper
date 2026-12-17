// Palette pass: intensity FBO -> palette colours with 4x4 Bayer dithering, plus glow and an amber accent ramp.
//   green:  index = clamp(floor(I * 5 + bayer(x, y)), 0, 5)        -> palette 0..5
//   amber:  index = clamp(floor(I * 3 + bayer(x, y)), 0, 3)        -> black, palette 6..8
// A texel is amber when it was written as (I, 0, 0): its green channel is well below its red one. Everything else
// writes grey and is green. Glow: dark texels (I < 0.35) are raised to the light of bright neighbours (I > 0.6)
// within 2 art pixels, which the dither turns into a soft halo, as in the original KETTEN artwork. It is a floor, not
// a sum, so the halo of the HUD does not depend on the dark layer moving behind it (REQ-11).
// The art pixel is derived from gl_FragCoord, so every p x p screen block reads the same texel and threshold (REQ-03).
#ifdef GL_ES
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#endif

uniform sampler2D u_texture;   // intensity FBO
uniform sampler2D u_palette;   // 9 x 1, Nearest
uniform vec2 u_artSize;        // FBO size in art pixels
uniform float u_pixelSize;     // screen pixels per art pixel (1..4)
varying vec2 v_texCoords;

float bayer2(vec2 a) {
    return mod(2.0 * a.x + 3.0 * a.y, 4.0);
}

float bayer4(vec2 art) {
    vec2 lo = mod(art, 2.0);
    vec2 hi = mod(floor(art * 0.5), 2.0);
    return (4.0 * bayer2(lo) + bayer2(hi) + 0.5) / 16.0;
}

float bright(vec2 art, vec2 off) {
    return max(0.0, texture2D(u_texture, (art + off + 0.5) / u_artSize).r - 0.6);
}

void main() {
    vec2 art = floor(gl_FragCoord.xy / u_pixelSize);
    vec4 t = texture2D(u_texture, (art + 0.5) / u_artSize);
    float intensity = t.r;
    float b = bayer4(art);
    vec3 colour;
    if (t.g < 0.5 * t.r) {
        float a = clamp(floor(intensity * 3.0 + b), 0.0, 3.0);
        float index = a < 0.5 ? 0.0 : 5.0 + a;
        colour = texture2D(u_palette, vec2((index + 0.5) / 9.0, 0.5)).rgb;
    } else {
        if (intensity < 0.35) {
            float g = bright(art, vec2(1.0, 0.0)) + bright(art, vec2(-1.0, 0.0))
                    + bright(art, vec2(0.0, 1.0)) + bright(art, vec2(0.0, -1.0))
                    + 0.5 * (bright(art, vec2(2.0, 0.0)) + bright(art, vec2(-2.0, 0.0))
                           + bright(art, vec2(0.0, 2.0)) + bright(art, vec2(0.0, -2.0))
                           + bright(art, vec2(1.0, 1.0)) + bright(art, vec2(-1.0, 1.0))
                           + bright(art, vec2(1.0, -1.0)) + bright(art, vec2(-1.0, -1.0)));
            intensity = max(intensity, min(0.35, 0.3 * g));
        }
        float index = clamp(floor(intensity * 5.0 + b), 0.0, 5.0);
        colour = texture2D(u_palette, vec2((index + 0.5) / 9.0, 0.5)).rgb;
    }
    gl_FragColor = vec4(colour, 1.0);
}
