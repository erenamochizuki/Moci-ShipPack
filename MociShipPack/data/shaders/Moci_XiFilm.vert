#version 120
varying vec2 maskUV, plateUV, hull;
void main() {
    gl_Position = ftransform();
    maskUV = gl_MultiTexCoord0.xy;
    plateUV = gl_MultiTexCoord1.xy;
    hull = gl_MultiTexCoord2.xy;
}
