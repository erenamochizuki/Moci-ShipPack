#version 120
uniform sampler2D scene, outline, plate;
uniform vec4 crop;
uniform vec2 extent;
uniform float clock, zoom, opacity;
uniform vec3 impact;
uniform bool hasPlate;
varying vec2 maskUV, plateUV, hull;
vec3 background(vec2 offset) {
    vec2 pixel = clamp(gl_FragCoord.xy-crop.xy+offset,vec2(0.5),extent-0.5);
    return texture2D(scene,pixel/crop.zw).rgb;
}
void main() {
    vec2 sx = normalize(dFdx(hull)), sy = normalize(dFdy(hull));
    float mask = texture2D(outline,maskUV).r;
    if (mask < 0.02) discard;
    if (hasPlate && all(greaterThanEqual(plateUV,vec2(0.0))) && all(lessThanEqual(plateUV,vec2(1.0)))) {
        mask *= 1.0-texture2D(plate,plateUV).r;
        if (mask < 0.02) discard;
    }
    float phase = dot(hull,vec2(.042,.028))-clock*1.05 + .25*sin(hull.y*.035+clock*.32);
    vec2 slope = vec2(cos(phase),.45*sin(phase+hull.x*.022));
    vec2 radial = hull-impact.xy;
    float radius = length(radial);
    float wave = (radius-impact.z*100.0)/7.0;
    float hit = exp(-wave*wave)*(1.0-smoothstep(0.0,.36,impact.z));
    // Screen-pixel budgets keep close-up armor details stable at every zoom.
    vec2 offset = .30*slope/max(1.0,length(slope)) + .20*hit*radial/max(radius,1.0);
    vec2 bend = vec2(dot(offset,sx),dot(offset,sy))*min(zoom,1.0);
    vec3 clear=background(vec2(0.0));
    float glint = pow(max(0.0,cos(phase)),6.0);
    vec3 glass = background(bend) + vec3(.004,.010,.014)*(glint+.45*hit);
    gl_FragColor=vec4(mix(clear,glass,clamp(mask*opacity*.70,0.0,1.0)),1.0);
}
