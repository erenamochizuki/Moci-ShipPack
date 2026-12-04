#version 120
// Texture coordinates carry local world coordinates: x along the muzzle facing, y across, in combat units.
varying vec2 uv;
varying float opacity;

void main() {
    gl_Position = ftransform();
    uv = gl_MultiTexCoord0.xy;
    opacity = gl_Color.a;
}
