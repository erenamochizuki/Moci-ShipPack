#version 120
uniform sampler2D field;
varying vec2 local;
varying vec3 flow;
varying float level;

// Periodic smooth noise (R), fine turbulence (G), sparse glints (B).
vec3 sampleField(vec2 p) {
    return texture2D(field, p).rgb;
}

void main() {
    float r2 = dot(local, local);
    if (r2 >= 1.0) discard;
    float fade = level * (1.0 - smoothstep(0.66, 1.0, r2));

    // Each octave advances to the right. Relative shear continually
    // changes the outline and folds the fine strands into the broad flow.
    vec2 p = local * vec2(0.61, 1.09) + flow.xy;
    vec2 wind = vec2(flow.z, 0.0);
    vec2 swell = sampleField(p - wind * 0.012).rg - 0.5;
    vec2 curl = sampleField((p - wind * 0.024) * 1.67 + swell * 0.125).gr - 0.5;
    vec2 bend = swell * vec2(0.023, 0.138) + curl * vec2(0.011, 0.043);
    vec3 body = sampleField((p - wind * 0.018 + bend) * 1.13);
    vec3 wisps = sampleField((p - wind * 0.025 + bend * 0.77) * vec2(1.96, 2.59));
    float cloud = body.r * 0.54 + wisps.r * 0.21 + body.g * 0.25;
    float cover = smoothstep(0.39, 0.75, cloud + 0.32 * swell.y);
    float gather = smoothstep(0.08, 0.86, 0.5 + swell.x - curl.y * 0.65);
    float filaments = smoothstep(0.29, 0.81, wisps.g + 0.21 * curl.x);
    float crest = smoothstep(0.53, 0.85, body.g + 0.26 * wisps.g);
    float veil = cover * (0.24 + 0.44 * filaments + 0.32 * crest);
    vec3 tint = mix(vec3(0.029, 0.116, 0.157), vec3(0.105, 0.285, 0.215), body.g);
    vec3 glow = tint * veil * (0.34 + 0.84 * gather);
    float sparks = sampleField((p - wind * 0.022 + bend * 0.08) * vec2(1.95, 1.13)).b;
    glow += vec3(0.38, 0.76, 0.64) * sparks * cover * (0.27 + gather);
    gl_FragColor = vec4(glow, fade);
}
