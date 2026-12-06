#version 120
varying vec3 jetCoord;
varying vec2 emission;

void main() {
    jetCoord = gl_MultiTexCoord0.xyz;
    emission = gl_Color.ra;
    gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
}
