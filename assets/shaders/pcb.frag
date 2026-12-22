// PCB: writes the intensity into the intensity FBO; the palette pass colours it (SDD §4.2).
#ifdef GL_ES
precision mediump float;
#endif
varying float v_intensity;
uniform float u_light;      // daylight (SDD §6.6) on board and bodies; 1 for the LEDs and their light

void main() {
    float i = v_intensity * u_light;
    gl_FragColor = vec4(i, i, i, 1.0);
}
