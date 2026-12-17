// Vegetation: intensity into the intensity FBO (SDD §4.2), plus the light of the two PCB LEDs (SDD §6.2):
//   + 0.35 · gain · max(0, 1 − distance / R) per LED, never above 0.85 (tint 5 stays for the LED itself).
// The LEDs stand between layer 2 and layer 3. Layer 2 is lit from the front (gain 1). Layer 3 stands in front of
// them and is backlit: edges, veins and thin stems glow, leaf fills let a little through (u_backlit). Layer 1 is
// too far away (gain 0).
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
uniform float u_ledGain;
uniform float u_backlit;
varying float v_rim;

void main() {
    float i = v_intensity;
    float l = max(0.0, 1.0 - distance(gl_FragCoord.xy, u_led0) / u_ledR)
            + max(0.0, 1.0 - distance(gl_FragCoord.xy, u_led1) / u_ledR);
    float response = mix(1.0, v_rim, u_backlit);
    i = min(i + 0.35 * u_ledOn * u_ledGain * response * l, max(i, 0.85));
    gl_FragColor = vec4(i, i, i, 1.0);
}
