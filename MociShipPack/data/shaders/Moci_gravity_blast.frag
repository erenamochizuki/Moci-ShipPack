#version 120
// Gravity Blast cannon (Nadesico B). Every pattern is generated from noise and analytic functions; no textures.
// uv carries local world coordinates in combat units. For the muzzle and the beam the origin is the muzzle,
// x along the weapon facing (the beam fires towards +x), y across. Other modes use their own origin.
varying vec2 uv;
varying float opacity;

uniform int uMode;        // 0 muzzle charge | 1 beam cone | 2 impact | 3 lens ring | 5 hull scar
uniform float uTime;      // seconds; shot time for muzzle and beam, own clock elsewhere
uniform float uSeed;
uniform float uLevel;     // beam brightness / impact strength
uniform float uCharge;    // charge 0..1 (mode 0)
uniform float uPulse;     // mode 0: 0 before ignition, 1 shortly after | mode 2: fresh-hit shock | mode 3: seconds since ignition | mode 5: age
uniform float uSize;      // size reference for quad modes
uniform float uShield;    // 1 on shields, 0 on hulls
uniform float uEnds[9];   // visible length of each ray, sorted by angle
uniform float uHits[9];   // current hit amount of each ray, 0..1
uniform float uAngles[9]; // angle of each ray relative to the weapon facing, radians, ascending
uniform float uFront;     // mode 1: beam front distance after ignition | mode 2: shield radius
uniform float uTail;      // mode 1: tail distance during shutdown, negative otherwise
uniform float uSide;      // mode 3: -1 draws the far half only, +1 the near half only

const vec3 WHITE = vec3(1.0, 0.98, 1.0);
const vec3 ICE = vec3(0.32, 0.64, 1.0);
const vec3 CYAN = vec3(0.52, 0.90, 1.0);
const vec3 BOLT = vec3(0.50, 0.86, 1.0);
const vec3 LILAC = vec3(0.56, 0.48, 1.0);
const vec3 DEEP = vec3(0.20, 0.26, 0.80);
const vec3 TEAL = vec3(0.22, 0.48, 0.58);
const vec3 MOLTEN = vec3(1.0, 0.82, 0.58);
const vec3 EMBER = vec3(0.95, 0.30, 0.08);
const float TAU = 6.2831853;
const int RAYS = 9;
const float BOW_GAP = 66.0; // inner faces of the two bows, measured from the beam axis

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

// Thin ridged noise for filaments stretched along the flow
float ridge(vec2 p) {
    float n = 1.0 - abs(2.0 * noise(p) - 1.0);
    return n * n;
}

float gauss(float d) {
    return exp(-d * d);
}

// One jagged lightning stroke: distance field across a path y = path, with a soft glow.
float stroke(float y, float path, float width) {
    float d = abs(y - path) / width;
    return gauss(d) + 0.16 * exp(-d * 0.45);
}

// ---------------------------------------------------------------- beam cone
// Radius of the white body. Mirrored by Moci_GravityBlastRenderer.coneRadius().
float coneRadius(float x) {
    float xc = max(x, 0.0);
    return 12.0 + 0.075 * xc + 24.0 * (1.0 - exp(-xc / 130.0));
}

float rayWeight(float a, float ray, float width) {
    float d = (a - ray) / width;
    return exp(-4.0 * d * d);
}

// End mask of one ray. Hit: stops at the surface, outer halo thins first. Miss: frays out at max range.
float rayMask(float rho, float end, float hit, float r, float erosion) {
    float de = end - rho;
    float dissipate = clamp(end * 0.24, 90.0, 340.0);
    float k = clamp(de / dissipate, -1.0, 1.0);
    float kk = clamp(k, 0.0, 1.0);
    float missMask = smoothstep(0.0, 0.85, k + 0.5 * erosion * (1.0 - kk));
    float ro = max(r - 0.7, 0.0);
    float hitMask = smoothstep(-2.0 - 30.0 * ro, 6.0 + 60.0 * ro, de + 4.0 * erosion);
    return mix(missMask, hitMask, hit);
}

vec3 cone() {
    float x = uv.x;
    float y = uv.y;
    float rho = length(uv);
    float theta = atan(y, max(x, 1.0));

    // The nine rays fan out from one point. Their ends are blended across the angle, so a ship
    // blocking one side cuts off only that side; past the nearest blocker the blend widens.
    float minEnd = uEnds[0];
    for (int i = 1; i < RAYS; i++) minEnd = min(minEnd, uEnds[i]);
    float spacing = max((uAngles[RAYS - 1] - uAngles[0]) / float(RAYS - 1), 0.002);
    float lw = spacing * (1.0 + 1.6 * clamp((rho - minEnd) / 450.0, 0.0, 1.0));
    float tc = clamp(theta, uAngles[0], uAngles[RAYS - 1]);
    float ws = 0.0, endSum = 0.0, hitSum = 0.0;
    for (int i = 0; i < RAYS; i++) {
        float w = rayWeight(tc, uAngles[i], lw);
        ws += w;
        endSum += uEnds[i] * w;
        hitSum += uHits[i] * w;
    }
    float end = endSum / ws;
    float hit = clamp(hitSum / ws, 0.0, 1.0);

    float de = end - rho;
    // Miss: widens and frays near max range. Hit: energy piles up against the surface
    float dissipate = clamp(end * 0.24, 90.0, 340.0);
    float kk = clamp(de / dissipate, 0.0, 1.0);
    float spread = mix(1.0 + 0.5 * (1.0 - kk) * (1.0 - kk), 1.0, hit);
    float pile = hit * exp(-max(de, 0.0) / 60.0);

    float shrink = pow(clamp(uLevel, 0.0, 1.0), 0.65);
    float R = coneRadius(x);
    // Gravity pulses: bulges travelling downrange
    float phase = (x - uTime * 2600.0) / 300.0;
    float bulge = pow(0.5 + 0.5 * cos(TAU * phase), 6.0);
    R *= (1.0 + 0.14 * bulge) * spread * (1.0 + 0.35 * pile);
    R = max(R * shrink, max(1.2, 1.5 * fwidth(y)));
    float r = abs(y) / R;
    float s = y / R;

    // Rolling plasma: domain-warped fbm. The cross axis follows the cone, so the pattern fans out with it
    vec2 flow = vec2(x * 0.0065 - uTime * 11.0, s * 1.5 + uSeed);
    vec2 warp = vec2(fbm(flow * 0.7 + vec2(3.1, 7.7)), fbm(flow * 0.7 + vec2(11.3, 2.9)));
    float f = fbm(flow + 1.4 * warp);
    // Long streaks along the flow, diverging with the cone
    float st = ridge(vec2(x * 0.0026 - uTime * 6.5, s * 4.5 + uSeed * 1.3) + 0.55 * warp);
    st = st * st * st;

    // A broad white-hot body with a flat top, as in the original artwork, then a thin blue skin
    float core = exp(-r * r * 1.25) + 0.45 * smoothstep(0.80, 0.30, r);
    float inner = exp(-r * r * 0.9) * (0.40 + 0.80 * f);
    float halo = exp(-max(r - 0.7, 0.0) * 3.0) * (0.25 + 0.75 * f);
    float wash = exp(-r * 0.85);

    // Lightning crawling along both edges: jagged strokes that re-strike many times a second.
    // The first four hug the edge of the body, the last four are thinner hooks just outside it.
    float bolts = 0.0;
    for (int i = 0; i < 8; i++) {
        float fi = float(i);
        float outer = step(3.5, fi);
        float side = mod(fi, 2.0) < 0.5 ? 1.0 : -1.0;
        float strike = floor(uTime * (14.0 + 6.0 * outer) + fi * 0.37);
        float sd = uSeed + fi * 17.0 + strike * 3.7;
        float meander = noise(vec2(x * (0.005 + 0.004 * outer) - uTime * 2.5, sd)) - 0.5;
        float zig = noise(vec2(x * 0.04, sd + 5.0)) - 0.5;
        float zag = noise(vec2(x * 0.15, sd + 9.0)) - 0.5;
        float path = side * R * (0.78 + 0.32 * outer + 0.5 * meander) + R * 0.16 * zig + (6.0 + 3.0 * outer) * zag;
        float width = max((0.9 + 0.005 * R) * (1.0 - 0.3 * outer), 0.8 * fwidth(y));
        float alive = smoothstep(0.32 + 0.18 * outer, 0.6 + 0.12 * outer,
                                 noise(vec2(x * (0.004 + 0.008 * outer) - uTime * 4.0, sd + 2.0)));
        bolts += stroke(y, path, width) * alive * (1.0 - 0.35 * outer);
    }
    bolts *= smoothstep(20.0, 150.0, x) * shrink;

    // Compression rings moving downrange, bowed forward like a lensed wavefront
    float rp = (x + 0.25 * R * r * r - uTime * 3300.0) / 210.0;
    float bp = (fract(rp) - 0.5) * 8.0;
    float ring = exp(-bp * bp) * exp(-r * r * 0.8) * smoothstep(60.0, 220.0, x);

    // Sparkles carried by the flow
    vec2 cell = vec2((x - uTime * 3000.0) / 16.0, s * 9.0);
    vec2 cf = fract(cell) - 0.5;
    float spark = step(0.965, hash2(floor(cell) + uSeed)) * exp(-dot(cf, cf) * 22.0) * exp(-r * r * 0.4);

    vec3 col = WHITE * core * 1.55
             + mix(ICE, CYAN, f) * inner * 0.80
             + mix(DEEP, ICE, f) * halo * 0.45
             + mix(ICE, WHITE, st) * st * exp(-r * r * 1.3) * 0.65
             + BOLT * bolts * 0.95
             + TEAL * wash * 0.18
             + CYAN * ring * 0.40
             + WHITE * spark * 0.8;
    col *= 1.0 + 1.2 * pile;
    col += WHITE * pile * exp(-r * r * 0.7) * 0.8;

    // Ignition front: a rounded mass pushed ahead, the centre leading and the edges trailing
    float rr = min(r, 1.4);
    float nose = uFront - 0.9 * R * (1.0 - sqrt(max(1.0 - rr * rr / 1.96, 0.0)));
    float frontMask = smoothstep(nose + 8.0, nose - 60.0, x);
    float travelling = 1.0 - smoothstep(end - 80.0, end, uFront);
    float hd = (x - nose + 30.0) / 70.0;
    float head = exp(-hd * hd) * travelling;
    col += (WHITE * exp(-r * r * 0.5) * 1.3 + CYAN * exp(-r * 0.7) * 0.7) * head;

    // Ends: mask per ray, blended with the angular weights
    float erosion = fbm(vec2(x * 0.016 - uTime * 5.0, s * 1.2 + 4.0 * uSeed)) - 0.5;
    float maskSum = 0.0;
    for (int i = 0; i < RAYS; i++) {
        float w = rayWeight(tc, uAngles[i], lw);
        maskSum += w * rayMask(rho, uEnds[i], uHits[i], r, erosion);
    }
    float endMask = maskSum / ws;

    // Shutdown: the tail leaves the muzzle and the remaining energy flows downrange
    float tailEdge = uTail + 60.0 * erosion;
    float tailMask = uTail < 0.0 ? 1.0 : smoothstep(tailEdge - 10.0, tailEdge + 90.0, x);

    // The halo opens as a cone from the muzzle instead of starting at a vertical line
    float startMask = smoothstep(-6.0, 10.0 + 35.0 * min(r, 3.0), x);
    // Fully dark before the strip edges (the strip is 3.3 radii wide on each side)
    float sideMask = 1.0 - smoothstep(2.3, 3.1, r);
    float fade = smoothstep(0.0, 0.2, uLevel);
    return col * endMask * frontMask * tailMask * startMask * sideMask * fade;
}

// ---------------------------------------------------------------- muzzle charge
// The muzzle sits at the root of the channel between the two bows. Charge builds an elongated
// white glow along that channel, with arcs jumping to the inner faces of the bows.
vec3 muzzle() {
    vec2 p = uv;
    float c = clamp(uCharge, 0.0, 1.0);
    float fired = clamp(uPulse, 0.0, 1.0);
    float L = clamp(uLevel, 0.0, 1.0);
    float t = uTime;
    // Size of the glow: grows with charge, then follows the beam. As the beam goes out it shrinks
    // back into a small round point that dims away.
    float g = mix(smoothstep(0.0, 1.0, c), pow(L, 0.6), fired);

    float beat = smoothstep(0.75, 1.0, c) * (1.0 - fired) * pow(0.5 + 0.5 * sin(t * (22.0 + 18.0 * c)), 4.0);
    float cx = 6.0 + 36.0 * g;
    vec2 e = vec2((p.x - cx) / (8.0 + 56.0 * pow(g, 1.5)), p.y / ((6.0 + 28.0 * g) * (1.0 + 0.15 * beat)));
    float glow = exp(-dot(e, e) * 2.2);
    float halo = exp(-length(e) * 1.3);
    float point = exp(-dot(p, p) / (25.0 + 500.0 * g));

    // Inside the glow: bright knots streaming forward along the channel
    vec2 kn = vec2(p.x * 0.05 - t * (4.0 + 10.0 * c), p.y * 0.12 + uSeed);
    float knots = pow(fbm(kn), 3.0) * 2.2 * glow;

    float arcs = 0.0;
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float strike = floor(t * (8.0 + 8.0 * c) + fi * 0.27);
        float h = hash1(strike * 1.7 + fi * 13.0 + uSeed);
        float side = h > 0.5 ? 1.0 : -1.0;
        float across = p.y * side;
        float x0 = 12.0 + 120.0 * hash1(h * 31.0 + fi);
        float jag = (noise(vec2(across * 0.09, strike + fi * 7.0)) - 0.5) * 22.0
                  + (noise(vec2(across * 0.4, strike * 2.0 + fi)) - 0.5) * 6.0;
        float d = abs(p.x - x0 - jag) / max(0.9, 0.8 * fwidth(p.x));
        float span = step(0.0, across) * (1.0 - smoothstep(BOW_GAP - 4.0, BOW_GAP + 2.0, across));
        float on = step(1.15 - 1.1 * c, hash1(h * 7.0 + 3.0));
        arcs += (gauss(d) + 0.2 * exp(-d * 0.5)) * span * on;
    }
    arcs *= smoothstep(0.25, 0.6, c) * (1.0 - fired);

    vec3 col = WHITE * glow * (1.8 + 0.8 * beat + 0.6 * fired)
             + mix(ICE, CYAN, 0.4) * halo * 0.40 * g
             + WHITE * knots
             + WHITE * point * 1.3 * g
             + BOLT * arcs * 0.95;
    col *= mix(smoothstep(0.0, 0.1, c), pow(L, 0.7), fired);
    return col * smoothstep(uSize, 0.8 * uSize, length(p));
}

// ---------------------------------------------------------------- lens ring
// A gravitational lens standing across the beam axis at the bows, seen at an angle: a thin ellipse
// whose minor axis lies along the beam. The far half is drawn under the hull, the near half over it.
// At ignition it bursts outwards from the bows, sends a crown of rays out, and is gone within half a second.
const float LENS_LIFE = 0.5;   // seconds; Moci_GravityBlastRenderer.RING_TIME must not be shorter
vec3 lens() {
    vec2 p = uv;
    float t = max(uPulse, 0.0);
    float k = clamp(t / LENS_LIFE, 0.0, 1.0);
    float grow = 1.0 - pow(1.0 - k, 3.0);
    float R = uSize * (0.3 + 0.9 * grow);
    float aspect = 0.28;
    vec2 q = vec2(p.x / aspect, p.y);
    float d = length(q);
    vec2 dir = q / max(d, 0.001);
    float side = dir.x;
    float keep = smoothstep(-0.08, 0.08, side * uSide);
    float near = 0.45 + 0.55 * smoothstep(-0.9, 0.9, side);

    float w = (3.0 + 0.03 * R) * (1.0 + 1.5 * k);
    float rd = (d - R) / w;
    float rim = gauss(rd);
    float rd2 = (d - 0.9 * R) / (0.45 * w);
    float edge = gauss(rd2) * 0.45;
    float shred = 0.75 + 0.25 * noise(dir * 4.0 + vec2(t * 2.0, uSeed));

    // Spokes: faint blue streaks radiating inside the lens, turning slowly
    float a = atan(dir.y, dir.x) + t * 0.5;
    float spokes = pow(0.5 + 0.5 * cos(a * 14.0 + 2.0 * noise(dir * 3.0 + uSeed)), 6.0)
                 * smoothstep(0.15 * R, 0.8 * R, d) * smoothstep(R, 0.85 * R, d);
    float veil = smoothstep(R, 0.5 * R, d) * 0.06;

    // Crown: thin rays leaving the rim right after ignition
    float bins = 40.0;
    float ang = (atan(dir.y, dir.x) / TAU + 0.5) * bins;
    float id = floor(ang);
    float fa = fract(ang) - 0.5;
    float hs = hash1(id + uSeed * 5.0);
    float len = R * (0.12 + 0.45 * hs * hs);
    float ad = fa * TAU * d / bins;
    float crown = exp(-ad * ad / 1.5) * smoothstep(R, R + 4.0, d) * (1.0 - smoothstep(R, R + len, d)) * step(0.45, hs);
    float crownLife = 1.0 - smoothstep(0.0, 0.6, k);

    float flash = exp(-dot(p, p) / 3500.0) * (1.0 - smoothstep(0.0, 0.25, t));
    float life = step(0.0001, 1.0 - k) * pow(1.0 - k, 1.6);

    vec3 col = vec3(0.86, 0.91, 1.0) * rim * shred * 1.1
             + CYAN * edge
             + ICE * spokes * 0.35
             + ICE * veil
             + vec3(0.80, 0.90, 1.0) * crown * crownLife * 0.9;
    col *= near * life;
    col += WHITE * flash * 1.5;
    return col * keep * clamp(uLevel, 0.0, 1.0);
}

// ---------------------------------------------------------------- impact
// Origin at the contact, beam arriving from -x. In this mode uFront is the shield radius (centre towards +x).
vec3 impact() {
    vec2 p = uv;
    float s = max(uSize, 1.0);
    float r = length(p);
    float t = uTime;

    // White-hot core flattened along the struck surface
    vec2 e = vec2(p.x / (0.18 * s), p.y / (0.42 * s));
    float core = exp(-dot(e, e));
    // The glow stays mostly on the shooter's side so the target does not read as a lit ball
    float glow = exp(-r / (0.55 * s)) * mix(1.0, 0.3, smoothstep(-0.1 * s, 0.4 * s, p.x));

    // Back-spray: a fan of streaks towards the shooter, few, uneven, slightly bent
    float th = atan(p.y, -p.x);
    float hemi = smoothstep(1.6, 0.85, abs(th));
    float bins = 11.0;
    float bent = th + 0.12 * sin(r * 0.04 + t * 3.0);
    float ang = bent / 3.14159 * bins;
    float id = floor(ang);
    float fa = fract(ang) - 0.5;
    float n = noise(vec2(id * 1.73 + uSeed, t * 5.0));
    float len = s * (0.30 + 1.5 * n * n);
    float arc = fa * r * 3.14159 / bins;
    float flow = fract(r / (0.35 * s) - t * 4.0 + hash1(id + uSeed));
    float streak = exp(-arc * arc / (0.5 + 0.0015 * r * r)) * (1.0 - smoothstep(0.15 * len, len, r)) * hemi
                 * (0.5 + 0.5 * smoothstep(0.0, 0.5, flow));

    // Lightning crawling out of the contact, re-striking quickly
    float arcs = 0.0;
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float strike = floor(t * 13.0 + fi * 0.31);
        float h = hash1(fi * 7.1 + strike * 1.3 + uSeed);
        float dirA = 3.14159 + (h - 0.5) * 4.0;
        vec2 dir = vec2(cos(dirA), sin(dirA));
        float along = dot(p, dir);
        float across = dot(p, vec2(-dir.y, dir.x));
        float jag = (noise(vec2(along * 0.08, fi * 11.0 + strike)) - 0.5) * (4.0 + 0.3 * along)
                  + (noise(vec2(along * 0.3, fi * 5.0 + strike)) - 0.5) * 4.0;
        float reach = s * (0.6 + 0.9 * hash1(h * 13.0));
        arcs += stroke(across, jag, 1.0) * step(0.0, along) * (1.0 - smoothstep(0.5 * reach, reach, along));
    }

    // Shields: light runs over the sphere with ripples
    float rs = max(uFront, s);
    float alongS = abs(p.y);
    float surf = rs - sqrt(max(rs * rs - p.y * p.y, 0.0));
    float ds = (p.x - surf) / (5.0 + 0.06 * alongS);
    float band = exp(-ds * ds) * step(alongS, rs);
    float rq = (fract(alongS / (0.30 * s) - t * 2.4) - 0.5) * 4.0;
    float ripple = exp(-rq * rq) * band * exp(-alongS / (0.9 * s));
    float sheen = band * exp(-alongS / (0.45 * s));

    // Shock ring on a fresh hit
    float on = 1.0 - smoothstep(0.0, 1.0, uPulse);
    float sq = (r - mix(0.1, 1.2, uPulse) * s) / (0.05 * s + 2.0);
    float shock = exp(-sq * sq) * on;

    vec3 hot = mix(mix(WHITE, MOLTEN, 0.35), WHITE, uShield);
    vec3 spray = mix(mix(CYAN, MOLTEN, 0.3 * smoothstep(0.0, s, r)), CYAN, uShield);
    vec3 col = hot * core * 1.7
             + mix(ICE, LILAC, 0.25) * glow * 0.30
             + spray * streak * 0.85
             + BOLT * arcs * 0.9
             + (CYAN * ripple * 0.9 + ICE * sheen * 0.8) * uShield
             + CYAN * shock * 0.8 * (1.0 - 0.6 * uShield)
             + WHITE * core * on * 0.8;
    col *= smoothstep(1.6 * s, 1.1 * s, r);
    return col * clamp(uLevel, 0.0, 1.5);
}

// ---------------------------------------------------------------- hull scar
vec3 scar() {
    vec2 p = uv;
    float r = length(p) / max(uSize, 1.0);
    float n = noise(p * 0.25 + uSeed);
    float blob = exp(-r * r * (2.2 - 0.8 * n));
    float age = clamp(uPulse, 0.0, 1.0);
    vec3 c = mix(mix(WHITE, MOLTEN, smoothstep(0.0, 0.25, age)), EMBER, smoothstep(0.25, 0.8, age));
    return c * blob * pow(1.0 - age, 1.6) * (0.6 + 0.4 * n) * 1.2;
}

void main() {
    vec3 light;
    if (uMode == 1) light = cone();
    else if (uMode == 0) light = muzzle();
    else if (uMode == 2) light = impact();
    else if (uMode == 3) light = lens();
    else light = scar();
    // Soft highlight compression: brightest parts approach white but keep gradation
    light = vec3(1.0) - exp(-light * 1.25);
    gl_FragColor = vec4(light, clamp(opacity, 0.0, 1.0));
}
