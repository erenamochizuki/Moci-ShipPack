#version 120
// Gravity Stream cannon. Every pattern is generated from noise and analytic functions; no textures.
// uv carries local world coordinates: x along the beam (fired towards +x), y across, in combat units.
varying vec2 uv;
varying float opacity;

uniform int uMode;      // 0 muzzle singularity | 1 beam | 2 impact | 3 ignition ring | 4 shutdown collapse | 5 hull scar
uniform float uTime;    // seconds; shot time for beam and singularity, own clock elsewhere
uniform float uSeed;
uniform float uLevel;   // beam brightness / impact strength
uniform float uCharge;  // charge 0..1 (mode 0)
uniform float uPulse;   // mode 4: -1..0 contraction, 0..1 burst; other modes: 0..1
uniform float uSize;    // size reference for quad modes
uniform float uShield;  // 1 on shields, 0 on hulls
uniform float uEnds[5]; // visible end of each of the five rays, sorted from right to left
uniform float uHits[5]; // current hit amount of each ray, 0..1
uniform float uLane;    // lateral spacing between rays
uniform float uFront;   // position of the beam front after ignition
uniform float uTail;    // tail position during shutdown; negative otherwise

const vec3 WHITE = vec3(1.0, 0.98, 1.0);
const vec3 ICE = vec3(0.30, 0.66, 1.0);
const vec3 CYAN = vec3(0.55, 0.90, 1.0);
const vec3 LILAC = vec3(0.50, 0.33, 1.0);
const vec3 DEEP = vec3(0.26, 0.14, 0.78);
const vec3 MOLTEN = vec3(1.0, 0.80, 0.55);
const vec3 EMBER = vec3(0.95, 0.30, 0.08);
const float TAU = 6.2831853;
const float WIDTH = 2.0;     // beam thickness multiplier; patterns that use absolute y scale with it
const int LANES = 5;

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

// ---------------------------------------------------------------- beam
float laneWeight(float y, float lane, float width) {
    float d = (y - lane) / width;
    return exp(-4.0 * d * d);
}

// End mask of one ray. Hit: stops at the surface, outer halo thins first. Miss: frays out at max range.
float laneMask(float x, float end, float hit, float r, float erosion) {
    float de = end - x;
    float dissipate = clamp(end * 0.24, 90.0, 340.0);
    float k = clamp(de / dissipate, -1.0, 1.0);
    float kk = clamp(k, 0.0, 1.0);
    float missMask = smoothstep(0.0, 0.85, k + 0.5 * erosion * (1.0 - kk));
    float ro = max(r - 0.8, 0.0);
    float hitMask = smoothstep(-2.0 - 25.0 * ro, 5.0 + 55.0 * ro, de + 3.0 * erosion);
    return mix(missMask, hitMask, hit);
}

vec3 body() {
    float x = uv.x;
    float y = uv.y;

    // Ray ends are blended across the beam: a ship blocking one side removes only that side.
    // Past the nearest blocker the blend widens, softening the shadow edge with distance.
    // Ray i sits at lateral offset (i - 2) * uLane.
    float minEnd = uEnds[0];
    for (int i = 1; i < LANES; i++) minEnd = min(minEnd, uEnds[i]);
    float lw = max(uLane, 1.0) * (1.0 + 1.6 * clamp((x - minEnd) / 450.0, 0.0, 1.0));
    float yc = clamp(y, -2.0 * uLane, 2.0 * uLane);
    float ws = 0.0, endSum = 0.0, hitSum = 0.0;
    for (int i = 0; i < LANES; i++) {
        float w = laneWeight(yc, (float(i) - 2.0) * uLane, lw);
        ws += w;
        endSum += uEnds[i] * w;
        hitSum += uHits[i] * w;
    }
    float end = endSum / ws;
    float hit = clamp(hitSum / ws, 0.0, 1.0);

    float de = end - x;
    // Miss: widens and dissipates near max range. Hit: energy piles up before the surface
    float dissipate = clamp(end * 0.24, 90.0, 340.0);
    float kk = clamp(de / dissipate, 0.0, 1.0);
    float spread = mix(1.0 + 0.65 * (1.0 - kk) * (1.0 - kk), 1.0, hit);
    float pile = hit * exp(-max(de, 0.0) / (38.0 * sqrt(WIDTH)));

    float shrink = pow(clamp(uLevel, 0.0, 1.0), 0.65);
    float rc = (26.0 + 16.0 * exp(-x / 110.0) + 0.010 * x) * WIDTH;
    // Gravity pulses: bulges travelling downrange
    float phase = (x - uTime * 2300.0) / 240.0;
    float bulge = pow(0.5 + 0.5 * cos(TAU * phase), 6.0);
    rc *= (1.0 + 0.22 * bulge) * spread * (1.0 + 0.45 * pile);
    rc = max(rc * shrink, max(1.2, 1.5 * fwidth(y)));
    float r = abs(y) / rc;

    // Rolling flow: domain-warped fbm, cross axis scaled with beam radius
    vec2 flow = vec2(x * 0.011 - uTime * 15.0, y / rc * 0.9 + uSeed);
    vec2 warp = vec2(fbm(flow * 0.6 + vec2(3.1, 7.7)), fbm(flow * 0.6 + vec2(11.3, 2.9)));
    float f = fbm(flow + 1.6 * warp);
    vec2 strand = vec2(x * 0.0045 - uTime * 7.5, y / WIDTH * 0.085 + uSeed * 1.7);
    float fil = ridge(strand + 0.8 * warp);
    fil = fil * fil * fil;

    float core = exp(-r * r * 4.5);
    float inner = exp(-r * r * 1.1) * (0.40 + 0.90 * f);
    float halo = exp(-r * 1.35) * (0.25 + 1.0 * f);
    float wisps = fil * exp(-r * 1.1) * smoothstep(0.7, 1.5, r);

    // Two wandering plasma tendrils: noise-driven paths that break up and weave around the core
    float helix = 0.0;
    for (int i = 0; i < 2; i++) {
        float fi = float(i);
        float drift = noise(vec2(x * 0.0065 - uTime * 7.0, fi * 13.0 + uSeed)) * 2.0 - 1.0;
        float wobble = noise(vec2(x * 0.021 - uTime * 16.0, fi * 29.0 + uSeed)) * 2.0 - 1.0;
        float yh = rc * (1.35 * drift + 0.35 * wobble) + (fi - 0.5) * rc * 0.9;
        float d = abs(y - yh) / (0.9 + 0.045 * rc);
        float alive = smoothstep(0.35, 0.70, noise(vec2(x * 0.005 - uTime * 10.0, fi * 5.0 + uSeed)));
        helix += (gauss(d) + 0.25 * exp(-d * 0.35)) * alive;
    }
    helix *= smoothstep(30.0, 130.0, x) * shrink;

    // Compression rings moving downrange, bowed forward like a lensed wavefront
    float rp = (x + 0.006 * y * y / (WIDTH * WIDTH) - uTime * 3100.0) / 175.0;
    float bp = (fract(rp) - 0.5) * 8.0;
    float ring = exp(-bp * bp) * exp(-r * r * 0.7) * smoothstep(60.0, 200.0, x);

    // Sparkles carried by the flow
    vec2 cell = vec2((x - uTime * 2600.0) / 14.0, y / (7.0 * WIDTH));
    vec2 cf = fract(cell) - 0.5;
    float spark = step(0.965, hash2(floor(cell) + uSeed)) * exp(-dot(cf, cf) * 22.0) * exp(-r * r * 0.35);

    vec3 col = WHITE * core * 1.35
             + mix(ICE, CYAN, f) * inner * 0.85
             + mix(DEEP, LILAC, f) * halo * 0.85
             + mix(LILAC, ICE, fil) * wisps * 0.55
             + vec3(0.70, 0.86, 1.0) * helix * 0.45
             + CYAN * ring * 0.55
             + WHITE * spark * 0.9;
    col *= 1.0 + 1.3 * pile;
    col += WHITE * pile * exp(-r * r * 0.8) * 0.8;

    // Ignition front: a brighter head rushing forward
    float frontMask = smoothstep(uFront + 8.0, uFront - 50.0, x);
    float travelling = 1.0 - smoothstep(end - 60.0, end, uFront);
    float hd = (x - uFront) / 55.0;
    float head = exp(-hd * hd) * travelling;
    col += (WHITE * exp(-r * r * 0.6) * 1.4 + ICE * exp(-r * 0.8) * 0.8) * head;

    // Ends: mask per ray, blended with the lateral weights
    float erosion = fbm(vec2(x * 0.018 - uTime * 5.0, y / WIDTH * 0.07 + 4.0 * uSeed)) - 0.5;
    float maskSum = 0.0;
    for (int i = 0; i < LANES; i++) {
        float w = laneWeight(yc, (float(i) - 2.0) * uLane, lw);
        maskSum += w * laneMask(x, uEnds[i], uHits[i], r, erosion);
    }
    float endMask = maskSum / ws;

    // Shutdown: the tail leaves the muzzle and the remaining energy flows downrange
    float tailEdge = uTail + 60.0 * erosion;
    float tailMask = uTail < 0.0 ? 1.0 : smoothstep(tailEdge - 10.0, tailEdge + 80.0, x);

    // Outer halo opens as a cone from the muzzle instead of starting at a vertical line
    float startMask = smoothstep(-4.0, 18.0 + 70.0 * min(r, 3.0), x);
    // Fully dark before the strip edges (uSize is the half height)
    float sideMask = 1.0 - smoothstep(0.55 * uSize, uSize, abs(y));
    float fade = smoothstep(0.0, 0.2, uLevel);
    return col * endMask * frontMask * tailMask * startMask * sideMask * fade;
}

// ---------------------------------------------------------------- muzzle singularity
vec3 singularity() {
    vec2 p = uv;
    float r = length(p);
    float a = atan(p.y, p.x + 0.00001);
    float c = clamp(uCharge, 0.0, 1.0);
    float fired = clamp(uPulse, 0.0, 1.0);
    float t = uTime;

    float beat = smoothstep(0.78, 1.0, c) * pow(0.5 + 0.5 * sin(t * (18.0 + 20.0 * c)), 4.0);
    float R = mix(6.0, 44.0, smoothstep(0.0, 1.0, c)) * (1.0 + 0.16 * beat);
    R = mix(R, 52.0 * pow(clamp(uLevel, 0.0, 1.0), 0.7) * (0.92 + 0.08 * sin(t * 37.0)), fired);
    R = max(R, 1.0);
    float rr = r / R;
    float core = exp(-rr * rr * 1.5);

    // Accretion disc: log-spiral arms spin faster with charge, outer edge contracts
    float outer = mix(200.0, 125.0, c);
    float spin = t * (1.6 + 5.0 * c);
    float lr = log(max(r, 1.0));
    float twist = 2.0 * fbm(p * 0.035 + vec2(t * 0.7, -t * 0.4));
    float arms = pow(0.5 + 0.5 * sin(3.0 * a + 5.5 * lr - spin * 2.2 + twist), 3.0);
    float disc = smoothstep(R * 0.9, R * 1.6, r) * exp(-max(r - R * 1.6, 0.0) / (outer * 0.35))
               * smoothstep(outer, outer * 0.6, r);
    float accretion = disc * (0.25 + 0.95 * arms);

    // Infalling streaks, each with its own speed, head pointing inwards
    // Streaks fall along the spiral: angle shifts with radius
    float bins = 34.0;
    float spiralA = a + 1.1 * lr - spin * 0.35;
    float ang = fract(spiralA / TAU + 0.5) * bins;
    float id = floor(ang);
    float fa = fract(ang) - 0.5;
    float hs = hash1(id + uSeed * 7.0);
    float travel = fract(r / outer * 1.3 + t * (0.9 + 1.4 * hs + 1.6 * c) + hs * 5.0);
    float arcDist = fa * TAU * r / bins;
    float thick = 0.7 + 2.2 * travel;
    float streak = (1.0 - smoothstep(0.0, 0.45, travel)) * smoothstep(0.0, 0.015, travel)
                 * exp(-arcDist * arcDist / thick) * step(0.45, hs) * (0.6 + 0.4 * hash1(id + 3.3))
                 * smoothstep(R * 1.2, R * 2.0, r) * smoothstep(outer * 1.15, outer * 0.7, r);

    // Einstein ring from bent light
    float rd = (r - R * 1.85 - 3.0 * sin(t * 9.0)) / (1.4 + 0.05 * R);
    float ring = exp(-rd * rd) * smoothstep(0.15, 0.6, c);

    float gather = (1.0 - fired) * smoothstep(0.0, 0.12, c);
    vec3 col = WHITE * core * 1.5 + ICE * exp(-r / (R * 1.6 + 1.0)) * 0.6;
    col += (mix(DEEP, LILAC, arms) * accretion * 0.7 + mix(LILAC, ICE, arms) * accretion * arms * 0.5
          + CYAN * streak * 1.1 + vec3(0.8, 0.92, 1.0) * ring * 0.9) * gather;
    col *= max(gather, fired * clamp(uLevel * 2.0, 0.0, 1.0));
    return col * smoothstep(uSize, uSize * 0.85, r);
}

// ---------------------------------------------------------------- impact
// Origin at the contact, beam arriving from -x. In this mode uFront is the shield radius (centre towards +x).
vec3 impact() {
    vec2 p = uv;
    float s = max(uSize, 1.0);
    float r = length(p);
    float t = uTime;

    // White-hot core flattened along the struck surface
    vec2 e = vec2(p.x / (0.16 * s), p.y / (0.38 * s));
    float core = exp(-dot(e, e));
    float glow = exp(-r / (0.55 * s));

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

    // Shields: light runs over the sphere with ripples
    float rs = max(uFront, s);
    float along = abs(p.y);
    float surf = rs - sqrt(max(rs * rs - p.y * p.y, 0.0));
    float ds = (p.x - surf) / (5.0 + 0.06 * along);
    float band = exp(-ds * ds) * step(along, rs);
    float rq = (fract(along / (0.30 * s) - t * 2.4) - 0.5) * 4.0;
    float ripple = exp(-rq * rq) * band * exp(-along / (0.9 * s));
    float sheen = band * exp(-along / (0.45 * s));

    // Shock ring on a fresh hit
    float on = 1.0 - smoothstep(0.0, 1.0, uPulse);
    float sq = (r - mix(0.1, 1.2, uPulse) * s) / (0.05 * s + 2.0);
    float shock = exp(-sq * sq) * on;

    vec3 hot = mix(mix(WHITE, MOLTEN, 0.55), WHITE, uShield);
    vec3 spray = mix(mix(CYAN, MOLTEN, 0.4 * smoothstep(0.0, s, r)), CYAN, uShield);
    vec3 col = hot * core * 1.6
             + mix(ICE, LILAC, 0.3) * glow * 0.5
             + spray * streak * 0.9
             + (CYAN * ripple * 0.9 + ICE * sheen * 0.8) * uShield
             + CYAN * shock * 0.8 * (1.0 - 0.6 * uShield)
             + WHITE * core * on * 0.8;
    col *= smoothstep(1.6 * s, 1.1 * s, r);
    return col * clamp(uLevel, 0.0, 1.5);
}

// ---------------------------------------------------------------- ignition ring
// One shock ring around the beam axis. It lies in a plane perpendicular to the beam and is seen at
// an angle, so it projects to a thin ellipse (minor axis along the beam). The near half, on the
// downrange side, is brighter and thicker than the far half. Rings expand in place at a fixed
// offset from the muzzle; they do not slide downrange.
float tiltedRing(vec2 p, float t, float delay, float offset, float r0, float r1, float seed) {
    float k = clamp((t - delay) / (1.0 - delay), 0.0, 1.0);
    float e = 1.0 - pow(1.0 - k, 3.0);
    float radius = mix(r0, r1, e);
    float aspect = 0.30;
    vec2 q = vec2((p.x - offset) / aspect, p.y);
    float d = length(q);
    vec2 dir = q / max(d, 0.001);
    float side = dir.x;                       // +1 near half, -1 far half
    float near = 0.35 + 0.65 * smoothstep(-0.9, 0.9, side);
    float width = (2.5 + 9.0 * e) * (0.6 + 0.5 * near);
    float rd = (d - radius) / width;
    float shred = 0.6 + 0.4 * noise(dir * 3.0 + vec2(t * 5.0, seed));
    float rim = exp(-rd * rd) * shred * near;
    // A faint sheet inside the ring gives it a disc-like volume
    float sheet = smoothstep(radius, radius * 0.55, d) * 0.10 * near;
    float life = step(0.0001, k) * pow(1.0 - k, 1.4);
    return (rim + sheet) * life;
}

vec3 ignition() {
    vec2 p = uv;
    float t = clamp(uPulse, 0.0, 1.0);
    float rings = tiltedRing(p, t, 0.00, 0.0, 60.0, 200.0, uSeed) * 1.25
                + tiltedRing(p, t, 0.10, 26.0, 55.0, 250.0, uSeed + 7.0)
                + tiltedRing(p, t, 0.20, 52.0, 50.0, 300.0, uSeed + 13.0) * 0.8;
    float r = length(p);
    float flash = exp(-r * r / 5000.0) * (1.0 - smoothstep(0.0, 0.35, t));
    float px = max(p.x, 0.0);
    float e = 1.0 - pow(1.0 - t, 3.0);
    float cone = exp(-abs(p.y) / (8.0 + 0.12 * px)) * smoothstep(-20.0, 0.0, p.x)
               * exp(-px / (260.0 * e + 20.0)) * (1.0 - t);
    vec3 col = mix(CYAN, WHITE, 0.25) * rings * 1.3 + WHITE * flash * 1.6 + vec3(0.8, 0.9, 1.0) * cone;
    return col * smoothstep(uSize, uSize * 0.9, max(abs(p.x), abs(p.y)));
}

// ---------------------------------------------------------------- shutdown collapse
// Shared by both Nadesico B cannons. Radius 1.0 is the outer damage radius.
// The weapon supplies signed progress so the brightest frame is tied to damage.
vec3 collapse() {
    vec2 p = uv / max(uSize, 1.0);
    float r = length(p);
    if (r > 1.55) return vec3(0.0);
    vec2 dir = p / max(r, 0.0001);
    if (uPulse < 0.0) {
        float t = clamp(1.0 + uPulse, 0.0, 1.0);
        float n = noise(dir * 2.5 + vec2(uSeed, t * 3.0));
        float ringR = 1.18 * (1.0 - t * t) * (0.92 + 0.16 * n);
        float rim = gauss((r - ringR) / (0.025 + 0.055 * (1.0 - t))) * smoothstep(0.0, 0.1, t);
        float fill = exp(-r * 3.6) * t * t;
        float lane = noise(dir * 13.0 + uSeed);
        float stream = smoothstep(0.58, 0.82, lane) * gauss((r - ringR - 0.12) * 7.0)
                     * smoothstep(0.0, 0.3, t) * (1.0 - smoothstep(0.75, 1.0, t));
        return (CYAN * rim * 1.3 + ICE * fill + LILAC * stream) * (1.0 - smoothstep(1.35, 1.55, r));
    }

    // Flash, rapidly expanding uneven shell and short jets in the thinning ejecta.
    float t = clamp(uPulse, 0.0, 1.0);
    float life = 1.0 - t;
    float expand = 1.0 - life * life * life;
    float flash = exp(-t * 10.0);
    float core = exp(-r / (0.14 + 0.16 * expand)) * flash;
    float n = fbm(dir * 4.0 + vec2(uSeed, t * 1.6));
    float radius = (0.08 + expand) * (0.90 + 0.20 * n);
    float shell = gauss((r - radius) / (0.031 + 0.058 * expand))
                * (0.35 + 1.15 * n) * pow(life, 1.35);
    float cloud = noise(p * 8.0 + dir * (3.0 - 6.0 * expand) + uSeed);
    float mist = gauss((r - radius * 0.74) * 4.0) * cloud * life * life;
    float jetNoise = fbm(dir * 8.0 + vec2(uSeed * 0.7, uSeed));
    float jetLength = radius * (0.47 + 0.67 * smoothstep(0.5, 0.85, jetNoise));
    float jets = smoothstep(0.55, 0.76, jetNoise) * smoothstep(0.02, 0.18, r)
               * (1.0 - smoothstep(0.55 * jetLength, jetLength, r)) * life * life;
    vec3 col = WHITE * core * 3.0 + mix(CYAN, LILAC, expand) * shell * 2.1
             + mix(ICE, LILAC, cloud) * mist * 1.4 + mix(CYAN, WHITE, jetNoise) * jets * 1.8;
    return col * (1.0 - smoothstep(1.35, 1.55, r));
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
    if (uMode == 1) light = body();
    else if (uMode == 0) light = singularity();
    else if (uMode == 2) light = impact();
    else if (uMode == 3) light = ignition();
    else if (uMode == 4) light = collapse();
    else light = scar();
    // Soft highlight compression: brightest parts approach white but keep gradation
    light = vec3(1.0) - exp(-light * 1.25);
    gl_FragColor = vec4(light, clamp(opacity, 0.0, 1.0));
}
