#version 120
varying vec2 local;
uniform sampler2D silhouette, paint, ventRays;
uniform vec4 crop, rayUV;
uniform float opacity, time;
uniform int trimPass;

float coverage(vec2 at, float footprint, float pixel) {
    return texture2D(silhouette, .5 + at / 512., log2(footprint / pixel)).a;
}

// Hue and chroma are both needed: cool panel lines and warm off-white paint retain their detail.
float gilding(vec3 color) {
    float chroma = color.r - color.b;
    float hue = (color.g - color.b) / max(chroma, .001);
    return smoothstep(.055, .20, chroma) * smoothstep(.38, .62, hue)
         * (1. - smoothstep(1.05, 1.32, hue)) * smoothstep(.15, .32, chroma / max(color.r, .001));
}

void main() {
    float pixel = max(.04, max(length(dFdx(local)), length(dFdy(local))));
    float surface = coverage(local, max(1., pixel), pixel);
    if (trimPass != 0) {
        if (surface < .03) discard;
        vec3 color = texture2D(paint, (gl_FragCoord.xy - crop.xy) * crop.zw).rgb;
        float gold = gilding(color) * smoothstep(.08, .93, surface);
        float relief = .12 + .29 * smoothstep(.17, .72, color.g);
        vec3 light = (1. - color) * vec3(.87, .67, .24) * gold * relief;
        gl_FragColor = vec4(opacity * light, 0.);
        return;
    }

    float r = length(local);
    vec2 ray = local / max(1., r);
    float spread = 0.;
    // Integrate along a radial line back to the armor. Long streaks can only originate on the suit.
    for (int i = 0; i < 12; ++i) {
        float d = (float(i) + .5) * 6.;
        spread += coverage(local - ray * d, 4. + .15 * d, pixel) * exp(-d / 24.);
    }
    float angle = atan(ray.y, ray.x) / 6.2831853;
    // The stock vent sheet contains fine radial streaks in alpha. Advect its longitudinal axis outwards.
    vec2 uv = fract(vec2(angle + .5, r / 110. - time * .42));
    float plume = texture2D(ventRays, rayUV.xy + uv * rayUV.zw).a;
    float lobe = .5 + .5 * sin(15. * angle * 6.2831853 + 1.7 * sin(7. * angle * 6.2831853) + .28 * sin(time));
    float shafts = spread * (.027 + .22 * plume + .074 * lobe * lobe);
    float lip = coverage(local, 3.5, pixel);
    float soft = coverage(local, 12., pixel);
    vec3 light = lip * vec3(1.12, .85, .45) + soft * vec3(.53, .33, .11)
               + shafts * vec3(1., .73, .36);
    gl_FragColor = vec4(opacity * (1. - surface) * light, 0.);
}
