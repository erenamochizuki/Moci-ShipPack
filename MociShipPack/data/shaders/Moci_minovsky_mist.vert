#version 120
varying vec2 local;
varying vec3 flow;
varying float level;

void main() {
    gl_Position = ftransform();
    local = gl_MultiTexCoord0.xy;
    flow = gl_MultiTexCoord1.xyz;
    level = gl_Color.a;
}
