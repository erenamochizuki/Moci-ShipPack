#version 120
varying vec3 jetCoord;  // projected depth fraction, lateral pixels, pixels beyond the lip
varying vec2 emission;  // advected nozzle pressure, overall visibility
uniform float phase;    // one cycle in four seconds
const float TAU = 6.2831853;

float soft(float x) { return exp(-x*x); }

void main() {
    float power = emission.x;
    float u = jetCoord.x / mix(.48, 1., power);
    float wander = .52*sin(TAU*(1.6*u - 3.*phase)) + .29*sin(TAU*(3.1*u - 5.*phase));
    float y = jetCoord.y - wander*smoothstep(.13,.79,u);
    float fade = 1.-smoothstep(.64, 1., u);
    // A hot throat feeds a widening sheath which then tapers into the wake.
    float radius = (4.2 + 39.*u) * pow(max(0., 1.-u), 2.0) + .9;
    radius *= mix(.67, 1., power);
    float v = y / radius;
    float core = soft(y / max(.65, radius*(.46-.22*min(u,1.))));
    float mantle = soft(v*1.16);
    float limb = soft((abs(v)-.82)*3.1);

    // Long streaks travel through the gas as in the Yamato jump jet.
    // Different speeds at the axis and the edge break up the compression fronts.
    float downstream = smoothstep(.025,.16,u);
    float shear = .19*sin(TAU*(1.7*u + .27*v - phase));
    float wave = .5+.5*cos(TAU*(4.1*u - 7.*phase + .18*v*v + shear));
    float packet = wave*wave*wave;
    float fine = .5+.5*sin(TAU*(6.7*u - 11.*phase - .43*v));
    float veins = soft((abs(v)-(.42+.13*fine))*5.);
    vec3 haze = vec3(.048,.13,.31)*soft(v*.64);
    vec3 shell = vec3(.09,.31,.68)*limb*(.60+.40*fine*downstream);
    vec3 gas = vec3(.12,.40,.72)*mantle*(.58+.50*downstream*packet);
    vec3 stream = vec3(.27,.59,.87)*veins*packet*downstream;
    vec3 axis = vec3(.73,.89,1.)*core*(.82-.42*min(u,1.)+.45*downstream*packet);
    vec3 throat = vec3(.26,.43,.55)*soft(y/4.0)*exp(-12.*u);
    vec3 light = (haze+shell+gas+stream+axis+throat)*fade;
    // The wall confines gas in the bore. Let it expand through the aperture
    // continuously where the two render layers meet.
    float aperture = 7. + .64*max(jetCoord.z,0.);
    float edge = 1.-smoothstep(.67*aperture,aperture,abs(jetCoord.y));
    gl_FragColor = vec4(light, power*emission.y*edge*smoothstep(0.,.024,jetCoord.x));
}
