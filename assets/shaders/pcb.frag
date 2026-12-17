// PCB: writes the intensity into the intensity FBO; the palette pass colours it (SDD §4.2).
#ifdef GL_ES
precision mediump float;
#endif
varying float v_intensity;

void main() {
    gl_FragColor = vec4(v_intensity, v_intensity, v_intensity, 1.0);
}
