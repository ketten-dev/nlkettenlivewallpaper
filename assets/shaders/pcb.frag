// PCB: writes the intensity into the intensity FBO; the palette pass colours it (SDD §4.2).
#ifdef GL_ES
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
#endif
varying float v_intensity;
uniform float u_light;      // daylight (SDD §6.6) on board and bodies; 1 for the LEDs and their light
uniform float u_vpy;        // horizon, screen px
uniform float u_pulse;      // energy pulse (Avenue): 0 at the front edge, 1 at the far edge
uniform float u_pulseGain;

void main() {
    float s = clamp(1.0 - gl_FragCoord.y / u_vpy, 0.05, 1.0);
    float q = (-log(s) / 2.302585 - u_pulse) * 13.0;
    float i = min(v_intensity * u_light * (1.0 + u_pulseGain * exp(-q * q)), 1.0);
    gl_FragColor = vec4(i, i, i, 1.0);
}
