// Vegetation: intensity into the intensity FBO (SDD §4.2), plus the light of the two PCB LEDs (SDD §6.2):
//   + 0.35 · max(0, 1 − distance / R) per LED, never above 0.85 (tint 5 stays for the LED itself).
// gl_FragCoord is in art pixels: the FBO has the art resolution.
#ifdef GL_ES
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#endif
varying float v_intensity;
uniform vec2 u_led0;
uniform vec2 u_led1;
uniform float u_ledR;
uniform float u_ledOn;

void main() {
    float i = v_intensity;
    float l = max(0.0, 1.0 - distance(gl_FragCoord.xy, u_led0) / u_ledR)
            + max(0.0, 1.0 - distance(gl_FragCoord.xy, u_led1) / u_ledR);
    i = min(i + 0.35 * u_ledOn * l, max(i, 0.85));
    gl_FragColor = vec4(i, i, i, 1.0);
}
