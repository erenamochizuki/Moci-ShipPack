#version 120
// Wave Motion Gun (Yamato). Every pattern is generated from noise and analytic functions; no textures.
// uv carries local world coordinates in combat units, x along the weapon facing (the beam fires towards +x),
// y across. The beam and the muzzle use the muzzle as origin, the head and the shockwaves their own centre.
varying vec2 uv;
varying float opacity;

uniform int uMode;      // 0 charge glow and bubble | 1 beam | 2 beam head | 3 shockwave | 4 ignition flash
uniform float uTime;    // seconds; shot time for the beam, head and charge
uniform float uSeed;
uniform float uLevel;   // beam brightness, or charge level in mode 0
uniform float uPulse;   // per-mode 0..1 progress (mode 0: bubble bursting after ignition, 0 before)
uniform float uSize;    // size reference: beam half width, bubble radius, head size, shock radius
uniform float uEnd;     // visible beam length (mode 1)
uniform float uTail;    // shutdown tail position, negative otherwise (mode 1)
uniform float uField;   // mode 0: weight of the inflow field and the bubble
uniform float uCore;    // mode 0: weight of the light in the muzzle (a twin gun draws the field once
                        // between its muzzles and the light at each muzzle)

const vec3 WHITE = vec3(1.0, 0.99, 1.0);
const vec3 CYAN = vec3(0.22, 0.78, 1.0);
const vec3 AQUA = vec3(0.55, 0.97, 1.0);
const vec3 BLUE = vec3(0.08, 0.38, 1.0);
const vec3 DEEP = vec3(0.05, 0.16, 0.72);
const vec3 BOLT = vec3(0.45, 0.70, 1.0);
const float TAU = 6.2831853;

float hash1(float n) {
    return fract(sin(mod(n, 289.0) * 43.7585) * 9183.4517);
}

float hash2(vec2 p) {
    p = mod(p, 289.0);
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash2(i);
    float b = hash2(i + vec2(1.0, 0.0));
    float c = hash2(i + vec2(0.0, 1.0));
    float d = hash2(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(vec2 p) {
    float sum = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        sum += amp * noise(p);
        p = p * 2.03 + vec2(17.1, 9.2);
        amp *= 0.5;
    }
    return sum / 0.9375;
}

float ridge(vec2 p) {
    float n = 1.0 - abs(2.0 * noise(p) - 1.0);
    return n * n;
}

float gauss(float d) {
    return exp(-d * d);
}

// One jagged lightning stroke across `along`: distance field to path, with a soft glow
float stroke(float across, float path, float width) {
    float d = abs(across - path) / width;
    return gauss(d) + 0.18 * exp(-d * 0.45);
}

// Glitter: one layer of hashed cells carried along the flow. Returns sparkle brightness.
float glitter(vec2 cell, float density, float seed) {
    vec2 id = floor(cell);
    vec2 f = fract(cell) - 0.5;
    float h = hash2(id + seed);
    float on = step(1.0 - density, h);
    vec2 jitter = vec2(hash2(id + seed + 7.1), hash2(id + seed + 3.3)) - 0.5;
    vec2 q = f - 0.6 * jitter;
    float twinkle = 0.55 + 0.45 * sin(uTime * 23.0 + h * 40.0);
    return on * exp(-dot(q, q) * 40.0) * twinkle;
}

// ---------------------------------------------------------------- beam
vec3 beam() {
    float x = uv.x;
    float y = uv.y;
    float level = clamp(uLevel, 0.0, 1.0);
    float shrink = pow(level, 0.6);
    float W = max(uSize, 1.0);

    // Leaves the muzzle narrow and widens over the first few hundred units, then swells with travelling pulses
    float R = W * (0.14 + 0.86 * (1.0 - exp(-x / 240.0)));
    float phase = (x - uTime * 1700.0) / 330.0;
    float bulge = pow(0.5 + 0.5 * cos(TAU * phase), 5.0);
    R *= (1.0 + 0.10 * bulge);
    R = max(R * shrink, max(1.5, 1.5 * fwidth(y)));
    float r = abs(y) / R;
    float s = y / R;

    // Rolling plasma, stretched downrange
    vec2 flow = vec2(x * 0.0075 - uTime * 13.0, s * 1.4 + uSeed);
    vec2 warp = vec2(fbm(flow * 0.7 + vec2(3.1, 7.7)), fbm(flow * 0.7 + vec2(11.3, 2.9)));
    float f = fbm(flow + 1.5 * warp);
    float st = ridge(vec2(x * 0.004 - uTime * 8.0, s * 5.0 + uSeed * 1.3) + 0.6 * warp);
    st = st * st * st;

    float core = exp(-r * r * 3.2) + 0.25 * smoothstep(0.45, 0.1, r);
    float inner = exp(-r * r * 0.9) * (0.40 + 0.90 * f);
    float halo = exp(-max(r - 0.75, 0.0) * 2.6) * (0.30 + 0.80 * f);

    // Three spiral filaments wound around the beam, wandering in radius and breaking up;
    // the far side of each turn is dimmer
    float helix = 0.0;
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float wander = noise(vec2(x * 0.004 - uTime * 3.0, fi * 13.0 + uSeed));
        float a = x * 0.010 - uTime * 7.5 + fi * TAU / 3.0 + uSeed + 2.5 * wander;
        float yh = R * (0.45 + 0.45 * wander) * sin(a);
        float depth = 0.25 + 0.75 * (0.5 + 0.5 * cos(a));
        float alive = smoothstep(0.30, 0.65, noise(vec2(x * 0.006 - uTime * 6.0, fi * 7.0 + uSeed)));
        helix += gauss((y - yh) / (1.4 + 0.03 * R)) * depth * alive;
    }
    helix *= smoothstep(30.0, 160.0, x);

    // Ragged wisps streaming off the edges
    float wisp = pow(ridge(vec2(x * 0.006 - uTime * 10.0, s * 3.0 + uSeed * 2.0) + 0.5 * warp), 4.0)
               * smoothstep(0.55, 0.95, r) * exp(-max(r - 1.0, 0.0) * 2.2);

    // Glitter in two scales streaming downrange, densest in the body
    float sp = glitter(vec2((x - uTime * 2100.0) / 9.0, s * 15.0), 0.16, uSeed)
             + 0.8 * glitter(vec2((x - uTime * 1300.0) / 16.0, s * 8.0), 0.10, uSeed + 5.0);
    sp *= exp(-r * r * 0.35);

    // Spherical wavefronts sweeping downrange: shells larger than the beam, bowed forward
    float rp = (x - uTime * 1500.0) / 280.0;
    float id = floor(rp);
    float cx = (id + 0.5) * 280.0 + uTime * 1500.0;
    float shellR = 1.7 * R;
    float yy = clamp(abs(y) / shellR, 0.0, 1.0);
    float bow = 0.42 * shellR * sqrt(1.0 - yy * yy);
    float sd = (x - cx - bow) / (3.0 + 0.04 * R);
    float shell = gauss(sd) * smoothstep(1.0, 0.75, yy) * (0.35 + 0.65 * yy) * smoothstep(80.0, 260.0, x);

    vec3 col = WHITE * core * 1.6
             + mix(CYAN, AQUA, f * f) * inner * 0.95
             + mix(DEEP, BLUE, f) * halo * 1.05
             + mix(CYAN, WHITE, st) * st * exp(-r * r * 0.9) * 0.70
             + AQUA * helix * 0.55
             + CYAN * wisp * 0.75
             + WHITE * sp * 1.8
             + CYAN * shell * 0.45;

    // The head drawn in mode 2 covers the end; here the body fades into it
    float rc = min(r, 2.5);
    float endX = uEnd - 45.0 * rc * rc;            // rounded front: the edges trail behind the axis
    float endMask = smoothstep(endX + 25.0, endX - 90.0, x);
    float erosion = fbm(vec2(x * 0.016 - uTime * 5.0, s * 1.2 + 4.0 * uSeed)) - 0.5;
    float tailEdge = uTail + 70.0 * erosion;
    float tailMask = uTail < 0.0 ? 1.0 : smoothstep(tailEdge - 10.0, tailEdge + 110.0, x);
    float startMask = smoothstep(-8.0, 12.0 + 40.0 * min(r, 3.0), x);
    float sideMask = 1.0 - smoothstep(2.4, 3.1, r);
    return col * endMask * tailMask * startMask * sideMask * smoothstep(0.0, 0.15, level);
}

// ---------------------------------------------------------------- beam head
// The front of the beam: a white-hot ball inside a translucent bubble, spitting lightning
vec3 head() {
    vec2 p = uv;
    float s = max(uSize, 1.0);
    float r = length(p);
    float t = uTime;
    float level = clamp(uLevel, 0.0, 1.0);

    float ball = exp(-r * r / (0.04 * s * s));
    float glow = exp(-r / (0.42 * s));
    // Bubble: brighter on the leading side
    float lead = smoothstep(-0.8, 0.8, p.x / max(r, 0.001));
    float shellR = s * (0.95 + 0.04 * sin(t * 11.0));
    float rim = gauss((r - shellR) / (0.035 * s + 2.0)) * (0.35 + 0.65 * lead);
    float veil = smoothstep(shellR, 0.3 * shellR, r) * 0.10;

    // Forward spray of fine rays
    float a = atan(p.y, p.x);
    float bins = 30.0;
    float k = (a / TAU + 0.5) * bins;
    float idx = floor(k);
    float fa = fract(k) - 0.5;
    float hs = hash1(idx + uSeed * 3.0 + floor(t * 9.0));
    float len = s * (0.6 + 1.1 * hs * hs);
    float arcd = fa * TAU * r / bins;
    float rays = exp(-arcd * arcd / 2.0) * (1.0 - smoothstep(0.2 * s, len, r)) * step(0.5, hs)
               * smoothstep(-0.2, 0.6, cos(a));

    // Lightning bolts radiating outwards, re-striking quickly
    float bolts = 0.0;
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float strike = floor(t * 12.0 + fi * 0.29);
        float h = hash1(fi * 7.3 + strike * 1.7 + uSeed);
        float dirA = (h - 0.5) * 5.2;
        vec2 dir = vec2(cos(dirA), sin(dirA));
        float along = dot(p, dir);
        float across = dot(p, vec2(-dir.y, dir.x));
        float jag = (noise(vec2(along * 0.045, fi * 11.0 + strike)) - 0.5) * (6.0 + 0.35 * along)
                  + (noise(vec2(along * 0.18, fi * 5.0 + strike)) - 0.5) * 7.0;
        float reach = s * (1.1 + 1.0 * hash1(h * 13.0));
        float w = max(1.8, 0.8 * fwidth(across));
        bolts += stroke(across, jag, w) * smoothstep(0.15 * s, 0.35 * s, along)
               * (1.0 - smoothstep(0.6 * reach, reach, along));
    }

    vec3 col = WHITE * ball * 2.2
             + mix(CYAN, AQUA, 0.5) * glow * 0.9
             + AQUA * rim * 0.75
             + CYAN * veil
             + mix(CYAN, WHITE, 0.4) * rays * 0.7
             + BOLT * bolts * 1.6;
    col *= smoothstep(2.3 * s, 1.9 * s, r);
    return col * level;
}

// ---------------------------------------------------------------- shockwave
// One area blast at the beam end: concentric spherical shells racing outwards to the damage radius
vec3 shock() {
    vec2 p = uv;
    float S = max(uSize, 1.0);
    float r = length(p);
    float t = clamp(uPulse, 0.0, 1.0);
    vec2 dir = p / max(r, 0.001);
    float n = noise(dir * 3.0 + vec2(uSeed, t * 2.0));

    float e = 1.0 - pow(1.0 - t, 2.5);
    float fade = pow(1.0 - t, 1.5) * smoothstep(0.0, 0.04, t);   // fades as soon as it starts to spread
    float shells = 0.0;
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float R = S * e * (1.0 - 0.18 * fi);
        float w = 2.0 + 0.012 * S * e * (1.0 + 0.6 * fi);
        float side = 0.70 + 0.30 * smoothstep(-0.9, 0.9, dir.x);    // the leading side is a little brighter
        shells += gauss((r - R * (0.985 + 0.03 * n)) / w) * side * (1.0 - 0.3 * fi);
    }
    float fill = smoothstep(S * e, 0.3 * S * e, r) * 0.035;
    float flash = exp(-r * r / (0.02 * S * S + 1.0)) * (1.0 - smoothstep(0.0, 0.25, t));

    vec3 col = mix(WHITE, CYAN, 0.25 + 0.6 * t) * shells * 1.7 + BLUE * fill + WHITE * flash * 1.6;
    return col * fade * smoothstep(1.05 * S, 0.98 * S, r);
}

// ---------------------------------------------------------------- charge and bubble
// The charge draws energy into the gun from the space in front of the bow. The Java side keeps some
// old effects (the orange glow, the flat flare, the arcs: Moci_WaveMotionGunChargeFx); this mode is the
// picture: luminous streams spiralling into the muzzle from a widening field, glitter carried
// along them, rings collapsing into the muzzle faster and faster, and the glow in the mouth. The
// colour runs from orange-red through white to cyan. In the last part of the charge (from
// BUBBLE_START, mirrored by Moci_WaveMotionGunRenderer) a bubble of energy inflates in front of the
// muzzle; at ignition (uPulse rising from 0 to 1) it tears apart and the beam bursts through;
// afterwards a light point stays at the muzzle.
// uLevel = charge 0..1, uSize = full bubble radius.
const float BUBBLE_START = 0.81;
const float FIELD_MIN = 160.0, FIELD_MAX = 420.0;   // inflow field radius at the start and at full charge

vec3 chargeColour(float c) {
    vec3 warm = mix(vec3(1.0, 0.42, 0.14), vec3(1.0, 0.93, 0.82), smoothstep(0.25, 0.55, c));
    return mix(warm, mix(AQUA, WHITE, 0.2), smoothstep(0.55, 0.85, c));
}

vec3 charge() {
    vec2 p = uv;
    float c = clamp(uLevel, 0.0, 1.0);
    float pop = clamp(uPulse, 0.0, 1.0);
    float fired = step(0.0001, uPulse);
    float t = uTime;
    float r = length(p);
    vec2 dir = p / max(r, 0.001);
    float a = atan(p.y, p.x + 0.00001);
    vec3 tint = chargeColour(c);

    // Inflow field: spiral streams moving inwards (the pattern travels down log(r) over time)
    float field = FIELD_MIN + (FIELD_MAX - FIELD_MIN) * smoothstep(0.0, 0.9, c);
    float lr = log(r + 18.0);
    float speed = 1.2 + 4.5 * c * c;
    // Seven spiral arms turning inwards, broken into dashes that travel down the arms
    float phase = a * 7.0 + lr * 5.0 - t * (1.0 + 3.5 * c);
    float arm = pow(0.5 + 0.5 * cos(phase), 12.0);
    float armId = floor(phase / TAU + 0.5);
    float dash = smoothstep(0.35, 0.75, noise(vec2(lr * 4.0 + t * speed, armId * 3.7 + uSeed)));
    vec2 q = vec2(a * 2.0 + 1.7 * lr, lr * 3.2 + t * speed);
    float fine = pow(ridge(q * vec2(2.0, 1.6) + vec2(7.3, uSeed)), 6.0);
    float streams = arm * dash;
    float forward = 0.40 + 0.60 * smoothstep(-0.7, 0.8, dir.x);          // mostly drawn in from ahead
    float zone = smoothstep(field, 0.35 * field, r) * smoothstep(6.0, 28.0, r) * forward;
    float inflow = (streams * 1.6 + fine * 0.25) * zone * (1.0 - fired);

    // Glitter carried inwards along the streams
    vec2 gc = vec2(lr * 14.0 + t * speed * 4.4, (a / TAU + 0.5) * 70.0 + 2.0 * lr);
    float sparks = glitter(gc, 0.09, uSeed + 9.0) * zone * (1.0 - fired) * smoothstep(0.05, 0.25, c);

    // Rings collapsing into the muzzle, faster as the charge builds
    float rate = 0.6 + 2.6 * c * c;
    float rings = 0.0;
    for (int i = 0; i < 3; i++) {
        float k = fract(-t * rate + float(i) / 3.0);
        float rr = field * k;
        rings += gauss((r - rr) / (2.0 + 0.012 * rr)) * (1.0 - k) * smoothstep(0.0, 0.15, k);
    }
    rings *= forward * smoothstep(0.15, 0.5, c) * (1.0 - fired) * 0.5;

    // Glow in the mouth of the muzzle, growing with the charge
    float g = mix(smoothstep(0.0, 1.0, c), 1.0, fired);
    vec3 glowCol = mix(tint, mix(AQUA, WHITE, 0.3), fired);
    float flick = 0.85 + 0.15 * noise(vec2(t * 22.0, uSeed));
    float core = exp(-r * r / (3.0 + 110.0 * g)) * (0.35 + 1.5 * g) * flick;
    float halo = exp(-r / (5.0 + 26.0 * g)) * 0.55 * g;

    // The bubble: inflates over the last part of the charge, then tears apart at ignition
    float b = clamp((c - BUBBLE_START) / (1.0 - BUBBLE_START), 0.0, 1.0);
    float grow = 1.0 - pow(1.0 - b, 2.2);
    float R = max(uSize, 1.0) * (0.12 + 0.88 * grow) * (1.0 + 0.9 * pop);
    float wobble = (noise(dir * 2.0 + vec2(t * 3.0, uSeed)) - 0.5) * 0.08 * (1.0 - pop);
    float rr = r / (R * (1.0 + wobble));
    float z = sqrt(max(1.0 - rr * rr, 0.0));
    vec2 sph = vec2(a * 1.4 + t * 2.6 + 2.5 * z, z * 2.6 - t * 2.0);
    float swirl = fbm(sph * 1.4 + uSeed);
    float veins = pow(ridge(sph * vec2(1.2, 2.4) + swirl), 3.0);
    float membrane = smoothstep(1.02, 0.96, rr) * (0.30 + 0.70 * swirl * swirl + 1.2 * veins * (1.0 - 0.4 * z));
    float fill = smoothstep(1.0, 0.0, rr) * (0.35 + 0.4 * swirl);      // the inside is packed with energy
    float rim = gauss((rr - 1.0) / (0.035 + 1.5 / R));
    // Tearing: patches of the membrane drop out as the shell flies outwards, then it fades
    float tear = smoothstep(pop * 1.3 - 0.15, pop * 1.3 + 0.05, noise(dir * 4.0 + vec2(uSeed, 3.0)));
    float shell = smoothstep(0.0, 0.08, b) * (fired > 0.5 ? tear * pow(1.0 - pop, 1.5) : 1.0);
    float burst = exp(-r * r / (0.09 * R * R + 1.0)) * (1.0 - smoothstep(0.0, 0.45, pop)) * fired;
    float beat = (0.85 + 0.15 * sin(t * 30.0)) * (1.0 - fired);

    vec3 col = (glowCol * core + glowCol * halo) * uCore
             + (tint * inflow * (0.5 + 0.7 * c) + WHITE * sparks * 1.3 + tint * rings) * uField
             + uField * (mix(BLUE, AQUA, swirl) * membrane * (1.0 + 0.3 * beat) + CYAN * fill * 0.6
                + mix(AQUA, WHITE, 0.35) * rim * 1.5) * shell
             + uField * WHITE * burst * 2.0;
    return col * smoothstep(0.0, 0.03, c) * smoothstep(1.05 * FIELD_MAX, FIELD_MAX, r);
}

// ---------------------------------------------------------------- ignition flash
vec3 ignition() {
    vec2 p = uv;
    float t = clamp(uPulse, 0.0, 1.0);
    float S = max(uSize, 1.0);
    float r = length(p);
    float e = 1.0 - pow(1.0 - t, 3.0);
    float flash = exp(-r * r / (0.06 * S * S)) * (1.0 - smoothstep(0.0, 0.4, t));
    // A thin ring seen at an angle (minor axis along the beam), expanding in place
    vec2 q = vec2(p.x / 0.3, p.y);
    float ring = gauss((length(q) - S * (0.2 + 0.8 * e)) / (3.0 + 0.05 * S * e)) * pow(1.0 - t, 1.5);
    float cone = exp(-abs(p.y) / (10.0 + 0.15 * max(p.x, 0.0))) * smoothstep(-30.0, 0.0, p.x)
               * exp(-max(p.x, 0.0) / (300.0 * e + 30.0)) * (1.0 - t);
    vec3 col = WHITE * flash * 2.0 + mix(AQUA, WHITE, 0.3) * ring * 1.2 + mix(CYAN, WHITE, 0.5) * cone;
    return col * smoothstep(S, 0.9 * S, max(abs(p.x), abs(p.y)));
}

void main() {
    vec3 light;
    if (uMode == 1) light = beam();
    else if (uMode == 2) light = head();
    else if (uMode == 3) light = shock();
    else if (uMode == 0) light = charge();
    else light = ignition();
    // Soft highlight compression: brightest parts approach white but keep gradation
    light = vec3(1.0) - exp(-light * 1.2);
    gl_FragColor = vec4(light, clamp(opacity, 0.0, 1.0));
}
