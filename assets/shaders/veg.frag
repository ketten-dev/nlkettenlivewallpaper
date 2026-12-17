// Vegetation into the intensity FBO, after the original KETTEN artwork:
// - Intensity: negative values in the mesh are amber accents, written as (I, 0, 0); the palette pass gives them
//   the amber ramp. Green parts are written grey.
// - LED light (SDD §6.2): + 0.35 · gain · response · max(0, 1 − distance / R) per LED on green parts, never above
//   0.85. Layer 2 stands behind the LEDs and is lit from the front; layer 3 stands in front of them and is backlit:
//   edges and thin stems glow, leaf fills let a little through (u_backlit). Layer 1 is too far away (gain 0).
// - Mosaic: the plants are built from tiles of (cell − gap) art pixels with dark joints, like an LED matrix. The
//   grid moves with the layer, so a plant keeps its tiles when the layer shifts.
// gl_FragCoord is in art pixels: the FBO has the art resolution.
#ifdef GL_ES
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#endif
varying float v_intensity;
varying float v_rim;
uniform vec2 u_led0;
uniform vec2 u_led1;
uniform float u_ledR;
uniform float u_ledOn;
uniform float u_ledGain;
uniform float u_backlit;
uniform vec2 u_shiftPx;
uniform float u_cell;
uniform float u_gap;

void main() {
    float amber = v_intensity < 0.0 ? 1.0 : 0.0;
    float i = abs(v_intensity);
    float l = max(0.0, 1.0 - distance(gl_FragCoord.xy, u_led0) / u_ledR)
            + max(0.0, 1.0 - distance(gl_FragCoord.xy, u_led1) / u_ledR);
    float response = mix(1.0, v_rim, u_backlit);
    i = min(i + (1.0 - amber) * 0.35 * u_ledOn * u_ledGain * response * l, max(i, 0.85));
    vec2 c = mod(floor(gl_FragCoord.xy) - u_shiftPx, u_cell);
    if (c.x >= u_cell - u_gap || c.y >= u_cell - u_gap) i *= 0.3;
    gl_FragColor = amber > 0.5 ? vec4(i, 0.0, 0.0, 1.0) : vec4(i, i, i, 1.0);
}
